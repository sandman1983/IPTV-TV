package com.example.iptvtv

import androidx.compose.foundation.background
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.border
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.animation.core.animateFloat
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.drawBehind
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.layout.onSizeChanged

// Catégorie choisie dans la barre horizontale : gardée pour la prochaine ouverture.
object StripState {
    var cat: String = ""
}

// Liste des chaînes horizontale (3e présentation) : rangée de cartes avec la vignette du programme,
// barre du bas avec pays, "All" et catégories.
// Gauche / droite : chaînes (ou catégories) ; Bas : catégories ; Haut : retour aux chaînes, puis la case « Up next ».
// Case « Up next » : Gauche / droite parcourent les programmes suivants (textes du haut et carte changent ensemble),
// OK : rappel / enregistrement ; Bas ou Retour : la carte quittée, sur le programme en cours.
// OK sur une catégorie : elle s'ouvre sur sa première chaîne. Appui long OK : éditer la chaîne / la catégorie.
@Composable
fun ChannelStrip(
    all: List<Channel>, current: Channel, epg: Epg, nowMs: Long, showNums: Boolean,
    cfgG: Cfg, country: String, editing: Boolean,
    recs: List<Rec>, remOn: Boolean, onDvr: (Channel, Prog, String) -> Unit,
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
    val favIds = Favs.ids
    val cats = remember(allC, favIds) { Favs.cats(allC, allC.map { it.cat }.distinct()) }
    // Catégories verrouillées (cadenas), à la fin ; « want » : celle qu'on vient d'ouvrir avec le code.
    val lockTags = Lock.tags(selCo, cats)
    var want by remember { mutableStateOf("") }
    val numOf = remember(all) { all.withIndex().associate { it.value.id to it.index + 1 } }

    // Ouverture : catégorie mémorisée si la chaîne en cours en fait partie, sinon celle de la chaîne en cours.
    var cat by remember {
        mutableStateOf(
            StripState.cat.takeIf { c -> c.isEmpty() || allC.any { Favs.isIn(it, c) && it.id == current.id } }
                ?: (if (allC.any { it.id == current.id }) current.cat else "")
        )
    }
    if (cat.isNotEmpty() && cat !in cats) cat = ""
    val list = remember(allC, cat, favIds) { if (cat.isEmpty()) allC else Favs.inCat(allC, cat) }
    fun listFor(c: String) = if (c.isEmpty()) allC else Favs.inCat(allC, c)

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
    // Infos en haut à gauche : celles de la chaîne choisie ; touche maintenue, elles attendent qu'on s'arrête (0,3 s).
    var heroId by remember { mutableStateOf(selId) }
    val heldLR = remember { booleanArrayOf(false) }
    LaunchedEffect(selId) { if (heldLR[0]) delay(300); heldLR[0] = false; heroId = selId }

    // Case « Up next » : programme choisi, retenu par son heure de début (la liste avance avec le temps) ; null = on est sur les cartes.
    var upAt by remember { mutableStateOf<Long?>(null) }
    val upCh = (if (upAt != null) list.getOrNull(selIdx) else null) ?: list.firstOrNull { it.id == heroId } ?: list.getOrNull(selIdx)
    val ups = remember(upCh?.epgId, epg, nowMs / 60_000L) { upCh?.let { epg.upcoming(it.epgId, 400) }.orEmpty() }
    val upIdx = upAt?.let { upIndex(ups.map { p -> p.start }, it) } ?: -1
    val upP = ups.getOrNull(upIdx)
    LaunchedEffect(selId, cat, ups.isEmpty()) { if (ups.isEmpty()) upAt = null }
    LaunchedEffect(selId, cat) { upAt = null }
    var dvr by remember { mutableStateOf<Pair<Channel, Prog>?>(null) }
    // Images des deux programmes suivants prêtes d'avance.
    val pfCtx = LocalContext.current
    LaunchedEffect(upIdx, heroId) {
        delay(200)
        PicPrefetch.run(pfCtx, ups.drop((upIdx + 1).coerceAtLeast(0)).take(2).map { it.icon }.filter { it.isNotBlank() })
    }

    // Barre du bas : [pays] (s'il y en a plusieurs), All, catégories.
    val hasCo = coList.size > 1
    val chips = remember(cats, hasCo, lockTags) { (if (hasCo) listOf("#co") else emptyList()) + listOf("") + cats + lockTags }
    var inCats by remember { mutableStateOf(false) }
    var chipIdx by remember { mutableStateOf(0) }
    fun chipOfCat() = chips.indexOf(cat).coerceAtLeast(0)

    val ls = rememberLazyListState(initialFirstVisibleItemIndex = (selIdx - 2).coerceAtLeast(0))
    val cs = rememberLazyListState()
    val chipBar = remember { BarGlide() }   // glissement de la barre (le même que le football)
    // Sélection « Sky Glass » : un seul cadre qui glisse d'une carte à l'autre. La carte choisie est centrée
    // (cartes coupées de la même largeur à gauche et à droite) ; près du début / de la fin de la liste,
    // la rangée ne peut plus défiler et c'est le cadre qui avance. Rangée et cadre glissent ensemble (même durée).
    val dens = LocalDensity.current
    val stepPx = with(dens) { (STRIP_W + STRIP_GAP).toPx() }
    val cardPx = with(dens) { STRIP_W.toPx() }
    val padPx = with(dens) { STRIP_PAD.toPx() }
    var rowW by remember { mutableStateOf(0) }
    val frameX = remember { androidx.compose.animation.core.Animatable(Float.NaN) }
    // Rangée sans fin (comme Sky Glass) : quand les cartes ne tiennent pas toutes à l'écran, la liste est répétée
    // et après la dernière chaîne vient la première (et inversement) : on glisse d'une carte, jamais de saut ni de fondu.
    // La carte choisie reste au centre. Si toutes les cartes tiennent à l'écran : rangée normale.
    val nL = list.size
    // Rangée sans fin désactivée (à la demande) : la liste commence à gauche par la 1re chaîne.
    // La boucle (dernière <-> première) se fait d'un saut direct, sans fondu ni défilement devant toute la liste.
    val endless = false
    val rep = if (endless) (2_000_000 / nL).coerceIn(4, 1000) else 1
    val vHold = remember { intArrayOf(-1) }
    val vKey = remember { arrayOf<Any?>(null) }
    val vSel = if (!endless || selIdx < 0) selIdx else {
        val key = Pair(list, rep)
        val old = vHold[0]
        val v = if (vKey[0] == key && old >= 0) {
            // Plus court chemin vers la chaîne choisie : Droite sur la dernière -> la première juste à côté.
            val cur = ((old % nL) + nL) % nL
            var d = selIdx - cur
            if (d > nL / 2) d -= nL
            if (d < -nL / 2) d += nL
            old + d
        } else (rep / 2) * nL + selIdx
        vHold[0] = v; vKey[0] = key
        v
    }
    fun targets(i: Int): Pair<Float, Float> {
        val n = if (endless) nL * rep else list.size
        val content = padPx * 2 + n * stepPx - (stepPx - cardPx)
        val maxS = (content - rowW).coerceAtLeast(0f)
        val s = (padPx + i * stepPx + cardPx / 2f - rowW / 2f).coerceIn(0f, maxS)
        return s to (padPx + i * stepPx - s)
    }
    // Vrai pendant que la rangée glisse : le bloc plein de Neon attend l'arrêt (il arrivait en retard, sur une autre carte que le cadre).
    var gliding by remember { mutableStateOf(false) }
    LaunchedEffect(vSel, cat, rowW, endless) {
        if (vSel < 0 || rowW <= 0) return@LaunchedEffect
        gliding = true
        val (s, fx) = targets(vSel)
        val cur = ls.firstVisibleItemIndex * stepPx + ls.firstVisibleItemScrollOffset
        // Ouverture, changement de catégorie ou grand écart : posé directement, sans glissade.
        if (frameX.value.isNaN() || kotlin.math.abs(s - cur) > stepPx * 6f) {
            try {
                val idx = (s / stepPx).toInt().coerceAtLeast(0)
                ls.scrollToItem(idx, (s - idx * stepPx).toInt().coerceAtLeast(0))
            } catch (e: Exception) { if (e is kotlinx.coroutines.CancellationException) throw e }
            frameX.snapTo(fx)
            gliding = false
            return@LaunchedEffect
        }
        // Touche maintenue : si la rangée a pris du retard (plus de 3 cartes), elle rattrape d'un coup, puis glisse normalement.
        val lag = s - cur
        if (kotlin.math.abs(lag) > stepPx * 3f) {
            try { ls.scrollBy(lag - kotlin.math.sign(lag) * stepPx) } catch (e: Exception) { if (e is kotlinx.coroutines.CancellationException) throw e }
        }
        val spec = androidx.compose.animation.core.tween<Float>(260, easing = androidx.compose.animation.core.FastOutSlowInEasing)
        kotlinx.coroutines.coroutineScope {
            val cur2 = ls.firstVisibleItemIndex * stepPx + ls.firstVisibleItemScrollOffset
            launch { try { ls.animateScrollBy(s - cur2, spec) } catch (e: Exception) { if (e is kotlinx.coroutines.CancellationException) throw e } }
            launch { frameX.animateTo(fx, spec) }
        }
        gliding = false
    }
    // En descendant sur la barre : elle ne bouge pas si la catégorie est déjà entièrement visible (comme le guide) ;
    // en la parcourant : la catégorie choisie reste en 3e position.
    val enterCats = remember { booleanArrayOf(false) }
    LaunchedEffect(chipIdx, inCats) {
        if (!inCats) return@LaunchedEffect
        if (enterCats[0]) {
            enterCats[0] = false
            val li = cs.layoutInfo
            val it0 = li.visibleItemsInfo.firstOrNull { it.index == chipIdx }
            if (it0 != null && it0.offset >= li.viewportStartOffset && it0.offset + it0.size <= li.viewportEndOffset) return@LaunchedEffect
        }
        chipBar.run(this, cs, (chipIdx - 2).coerceAtLeast(0))
    }
    // Catégorie choisie : la chaîne en cours si elle en fait partie (comme Sky / TiviMate), sinon la première.
    fun startOf(c: String): Int = listFor(c).let { l -> if (l.any { it.id == current.id }) current.id else l.firstOrNull()?.id ?: Int.MIN_VALUE }
    LaunchedEffect(want, cats) { if (want.isNotEmpty() && want in cats) { cat = want; selId = startOf(want); want = "" } }
    // Comme le guide : la catégorie s'ouvre quand on s'y pose (0,3 s), sans OK ; les chaînes repartent de la première.
    // Le pays reste sur OK (il change la liste des catégories). OK sur une catégorie descend sur les chaînes.
    LaunchedEffect(chipIdx, inCats) {
        if (!inCats) return@LaunchedEffect
        val c = chips.getOrNull(chipIdx) ?: return@LaunchedEffect
        if (c == "#co" || c == cat || isLocked(c)) return@LaunchedEffect
        delay(300)
        cat = c
        selId = startOf(c)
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
            val isOk = k == Key.DirectionCenter || k == Key.Enter || k == Key.NumPadEnter
            when {
                k == Key.Back || k == Key.Escape -> {
                    if (ev.type == KeyEventType.KeyUp) { if (upAt != null) upAt = null else onClose() }
                    true
                }
                // Dans la case « Up next ».
                upP != null && !inCats && isOk -> { val ch = upCh; if (ch == null) true else okLong(ev, okFired, { dvr = Pair(ch, upP) }, { dvr = Pair(ch, upP) }) }
                upP != null && !inCats && down && k == Key.DirectionRight -> { ups.getOrNull(upIdx + 1)?.let { upAt = it.start }; true }
                upP != null && !inCats && down && k == Key.DirectionLeft -> { ups.getOrNull(upIdx - 1)?.let { upAt = it.start }; true }
                upP != null && !inCats && down && k == Key.DirectionDown -> { upAt = null; true }
                isOk && !inCats -> {
                    val ch = list.getOrNull(selIdx)
                    if (ch == null) true
                    else okLong(ev, okFired, { StripState.cat = cat; FavZap.on = cat == Favs.CAT; onPick(ch) }, { onEdit(ch) })
                }
                isOk && inCats -> {
                    val c = chips.getOrNull(chipIdx)
                    if (c == null) true
                    else if (isLocked(c)) okLong(ev, okFired, { Lock.gate(true) { want = c.drop(1); inCats = false } }, { })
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
                            selId = startOf(c)
                            inCats = false
                        }, { if (c.isNotEmpty() && c != Favs.CAT) onEditCat(c) })
                    }
                }
                !down -> false
                k == Key.DirectionLeft -> {
                    heldLR[0] = ev.nativeKeyEvent.repeatCount > 0
                    if (inCats) chipIdx = (chipIdx - 1).coerceAtLeast(0)
                    else if (list.isNotEmpty()) selId = list[(selIdx - 1 + list.size) % list.size].id
                    true
                }
                k == Key.DirectionRight -> {
                    heldLR[0] = ev.nativeKeyEvent.repeatCount > 0
                    if (inCats) chipIdx = (chipIdx + 1).coerceAtMost(chips.size - 1)
                    else if (list.isNotEmpty()) selId = list[(selIdx + 1) % list.size].id
                    true
                }
                k == Key.DirectionDown -> {
                    if (!inCats && ev.nativeKeyEvent.repeatCount == 0) { chipIdx = chipOfCat(); enterCats[0] = true; inCats = true }
                    true
                }
                k == Key.DirectionUp -> {
                    if (inCats) inCats = false
                    // Touche maintenue depuis les catégories : on s'arrête sur les cartes.
                    else if (upAt == null && ev.nativeKeyEvent.repeatCount == 0 && list.isNotEmpty()) {
                        heroId = selId
                        list.getOrNull(selIdx)?.let { c -> epg.upcoming(c.epgId, 1).firstOrNull()?.let { upAt = it.start } }
                    }
                    true
                }
                else -> false
            }
        }.focusRequester(rootFr).focusable()
    ) {
        // Fondu comme le Replay : l'écran s'assombrit à gauche et en bas pour lire les infos ; la vidéo reste visible en haut à droite.
        val base = if (Th.tinted) Th.veil else Th.bgBottom
        val vk = if (Th.tinted) 0.72f else 1f      // Neon : voile sombre et léger
        Box(Modifier.fillMaxSize().background(Brush.horizontalGradient(0f to base.copy(alpha = 0.98f * vk), 0.32f to base.copy(alpha = 0.91f * vk), 0.51f to base.copy(alpha = 0.64f * vk), 0.69f to base.copy(alpha = 0.25f * vk), 0.87f to base.copy(alpha = 0.06f * vk), 1f to Color.Transparent)))
        // Coin haut gauche (derrière les infos) encore un peu plus sombre, qui s'estompe en arc de cercle.
        Box(Modifier.fillMaxSize().drawBehind {
            drawRect(Brush.radialGradient(
                0f to base.copy(alpha = 0.60f * vk), 0.45f to base.copy(alpha = 0.35f * vk), 0.75f to base.copy(alpha = 0.10f * vk), 1f to Color.Transparent,
                center = androidx.compose.ui.geometry.Offset.Zero, radius = size.width * 0.67f
            ))
        })
        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0f to base.copy(alpha = 0.30f * vk), 0.20f to Color.Transparent, 0.46f to base.copy(alpha = 0.22f * vk), 0.60f to base.copy(alpha = 0.68f * vk), 0.75f to base.copy(alpha = 0.88f * vk), 1f to base.copy(alpha = 0.96f * vk))))
        // Infos de la chaîne choisie en haut à gauche (même place que dans le Replay).
        upCh?.let { sc ->
            Column(Modifier.align(Alignment.TopStart).padding(start = 48.dp, top = 42.dp).width(400.dp)) {
                StripHero(sc, upP ?: epg.now(sc.epgId), sc.id == current.id && upP == null, nowMs, coming = upP != null)
            }
        }
        Column(
            Modifier.align(Alignment.BottomStart).fillMaxWidth()
                // Les cartes ont déjà leur fond : l'ombre reste légère derrière elles et ne fonce que sous les catégories.
                .background(Brush.verticalGradient(0f to Color.Transparent, 0.55f to Color.Transparent, 0.8f to (if (Th.tinted) Th.night(0x66) else Th.ovMid), 1f to (if (Th.tinted) Th.night(0xA6) else Th.ovEnd)))
                .padding(top = 6.dp, bottom = 14.dp)
        ) {
            // Toujours à la même place, juste au-dessus des cartes, avec ou sans description en haut.
            Box(Modifier.padding(start = 48.dp).width(400.dp).height(28.dp)) {
                val sc = upCh
                val p = upP ?: ups.firstOrNull()
                if (sc != null && p != null) UpNextBox(sc, p, upP != null, upIdx > 0, upIdx < ups.lastIndex, recs, nowMs)
            }
            val rowFs by androidx.compose.animation.core.animateFloatAsState(if (ls.canScrollBackward) 1f else 0f, label = "rowFs")
            val rowFe by androidx.compose.animation.core.animateFloatAsState(if (ls.canScrollForward) 1f else 0f, label = "rowFe")
            var tileH by remember { mutableStateOf(0) }
            val frameA by androidx.compose.animation.core.animateFloatAsState(if (inCats || selIdx < 0) 0f else if (upP != null) 0.55f else 1f, androidx.compose.animation.core.tween(180), label = "frameA")
            Box(Modifier.fillMaxWidth().onSizeChanged { rowW = it.width }) {
            LazyRow(
                state = ls,
                userScrollEnabled = false,
                // Bords gauche et droit en fondu : la carte coupée au bord s'efface au lieu d'être tranchée net.
                modifier = Modifier.fillMaxWidth()
                    .graphicsLayer { compositingStrategy = androidx.compose.ui.graphics.CompositingStrategy.Offscreen }
                    .drawWithContent {
                        drawContent()
                        // Fondu seulement du côté où il reste des cartes : au bout de la liste, la carte est nette.
                        if (rowFs > 0.01f || rowFe > 0.01f) {
                            val e = (if (Th.tinted) 22.dp else 56.dp).toPx() / size.width
                            drawRect(
                                Brush.horizontalGradient(
                                    0f to Color.Black.copy(alpha = 1f - rowFs), e to Color.Black,
                                    1f - e to Color.Black, 1f to Color.Black.copy(alpha = 1f - rowFe)
                                ),
                                blendMode = androidx.compose.ui.graphics.BlendMode.DstIn
                            )
                        }
                    },
                horizontalArrangement = Arrangement.spacedBy(STRIP_GAP),
                // Les cartes restent au même niveau (plus d'élévation) : petite marge pour la lueur du cadre.
                contentPadding = PaddingValues(start = STRIP_PAD, end = STRIP_PAD, top = STRIP_TOP, bottom = 16.dp),
                verticalAlignment = Alignment.Bottom
            ) {
                if (endless) {
                    items(nL * rep, key = { it }) { vi ->
                        val ch = list[vi % nL]
                        StripTile(ch, epg.now(ch.epgId), numOf[ch.id] ?: 0, showNums, vi == vSel && !inCats, vi == vSel, ch.id == current.id, nowMs,
                            Modifier.onSizeChanged { if (it.height > 0) tileH = it.height })
                    }
                } else itemsIndexed(list, key = { _, ch -> ch.id }) { i, ch ->
                    StripTile(ch, epg.now(ch.epgId), numOf[ch.id] ?: 0, showNums, i == selIdx && !inCats && upP == null, i == selIdx, ch.id == current.id, nowMs,
                        Modifier.onSizeChanged { if (it.height > 0) tileH = it.height }, still = !gliding, coming = if (i == selIdx) upP else null)
                }
            }
            // Le cadre de sélection, dessiné une seule fois par-dessus la rangée, glisse d'une carte à l'autre.
            if (tileH > 0 && !frameX.value.isNaN() && frameA > 0.01f) {
                val topPx = with(dens) { STRIP_TOP.roundToPx() }
                StripFrame(
                    frameA,
                    Modifier.offset { androidx.compose.ui.unit.IntOffset(frameX.value.toInt(), topPx) }
                        .size(STRIP_W, with(dens) { tileH.toDp() })
                )
            }
            }
            // Barre des catégories : barre de verre comme le guide et le replay.
            PillBar(Modifier.padding(start = 24.dp, end = 24.dp, top = 10.dp).fillMaxWidth(), fadeStart = cs.canScrollBackward, fadeEnd = cs.canScrollForward) {
                LazyRow(
                    state = cs,
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    contentPadding = PaddingValues(end = 30.dp)
                ) {
                    itemsIndexed(chips) { i, c ->
                        if (c == "#co") {
                            // Pays : un filtre, pas une catégorie → globe + séparateur.
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                PillTab(countryLabel(selCo), false, inCats && i == chipIdx, globe = true)
                                PillDivider()
                            }
                        } else {
                            PillTab(if (c.isEmpty()) tr("All") else if (isLocked(c)) c.drop(1) else catName(c), c == cat, inCats && i == chipIdx, active = inCats,
                                leading = if (isLocked(c)) ({ LockIcon(if (inCats && i == chipIdx) pillInk() else Th.text.copy(alpha = 0.72f), Modifier.size(13.dp)) }) else null)
                        }
                    }
                }
            }
        }
        dvr?.let { d ->
            DvrMenu(
                d.first, d.second, recs, remOn, nowMs, onDvr,
                onWatch = { dvr = null; StripState.cat = cat; onPick(d.first) }, onClose = { dvr = null }
            )
        }
    }
}

// Place du programme choisi dans la liste qui avance : le même (même heure de début), sinon le premier qui commence après ; -1 = plus rien.
internal fun upIndex(starts: List<Long>, at: Long): Int = starts.indexOfFirst { it >= at }.let { if (it < 0) starts.lastIndex else it }

// Case « Up next » : au repos, le programme suivant ; choisie, le programme parcouru avec ‹ › tant qu'il en reste.
@Composable
private fun UpNextBox(ch: Channel, p: Prog, on: Boolean, before: Boolean, after: Boolean, recs: List<Rec>, nowMs: Long) {
    val sh = RoundedCornerShape(8.dp)
    val solid = on && Th.solidFocus
    val ink = if (solid) Th.focusText else Th.text
    val sub = if (solid) Th.focusSub else Th.sub
    Row(
        Modifier.fillMaxSize().clip(sh)
            .background(if (solid) Th.focusBg else if (on) Th.w(0x33) else TILE_DARK)
            .then(if (on) Modifier.glassFrame(sh, width = 2.dp) else Modifier.glassEdge(sh))
            .padding(horizontal = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (!on) Text(nextWord(), color = sub, fontSize = 13.sp, maxLines = 1, softWrap = false, modifier = Modifier.padding(end = 10.dp))
        else Text("\u2039", color = ink.copy(alpha = if (before) 1f else 0.25f), fontSize = 17.sp, lineHeight = 18.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(end = 10.dp))
        Text(hm(p.start), color = ink, fontSize = 13.sp, fontWeight = FontWeight.Bold, maxLines = 1, softWrap = false, modifier = Modifier.padding(end = 8.dp))
        Text(p.title, color = ink, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
        // Déjà prévu : on le voit ici, avant de le demander deux fois.
        val id = "${ch.id}_${p.start}"
        if (recs.any { it.id == id + "_rec" && (it.state == "scheduled" || it.state == "recording") }) RecMark(ch.id, p, Modifier.padding(start = 8.dp), onLight = solid)
        if (recs.any { it.id == id + "_rem" && it.state == "scheduled" }) UpMark(tr("REMIND"), if (solid) Th.focusText else Th.sel)
        // Autre jour : dit clairement (« 20:00 » demain se lisait comme ce soir).
        val day = dayLabel(p.start, nowMs)
        if (day != dayLabel(nowMs, nowMs)) Text(day, color = sub, fontSize = 12.sp, maxLines = 1, softWrap = false, modifier = Modifier.padding(start = 8.dp))
        if (on) Text("\u203A", color = ink.copy(alpha = if (after) 1f else 0.25f), fontSize = 17.sp, lineHeight = 18.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(start = 10.dp))
        // Au repos : petit chevron vers le haut, la touche qui y mène.
        else Box(Modifier.padding(start = 10.dp).size(9.dp, 5.dp).drawBehind {
            val w = 1.6.dp.toPx()
            drawLine(sub, androidx.compose.ui.geometry.Offset(0f, size.height), androidx.compose.ui.geometry.Offset(size.width / 2f, 0f), w)
            drawLine(sub, androidx.compose.ui.geometry.Offset(size.width / 2f, 0f), androidx.compose.ui.geometry.Offset(size.width, size.height), w)
        })
    }
}

// Haut de l'écran, comme l'accueil : logo + chaîne, titre, horaire avec barre, puis la description qui défile lentement.
@Composable
private fun StripHero(ch: Channel, p: Prog?, playing: Boolean, nowMs: Long, coming: Boolean = false) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        if (ch.icon.isNotBlank()) {
            EvenLogo(ch.icon, ch.invert, 56.dp, 30.dp, Modifier.padding(end = 10.dp), ay = 0.5f)
        }
        OutlinedName(niceName(ch.name), 16.sp, Modifier.weight(1f, fill = false))
        if (ch.arch > 0) ReplayIcon(Th.sel, 12.dp, Modifier.padding(start = 8.dp))
        if (playing) {
            Spacer(Modifier.width(10.dp))
            EqBars()
        }
    }
    Text(
        p?.title?.ifBlank { null } ?: tr("No guide information"), color = if (p != null) Th.text else Th.sub, fontSize = 20.sp, fontWeight = FontWeight.Bold,
        maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 2.dp)
    )
    if (p == null) return
    // Programme à venir : son horaire et son jour, à la place de la barre.
    if (coming) Text("${dayLabel(p.start, nowMs)}  ·  ${hm(p.start)} – ${hm(p.stop)}", color = Th.sub, fontSize = 14.sp, maxLines = 1, softWrap = false, modifier = Modifier.padding(top = 2.dp))
    else Row(Modifier.width(250.dp).padding(top = 2.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(hm(p.start), color = Th.sub, fontSize = 14.sp)
        Bar(fracOf(p, nowMs), Modifier.weight(1f).padding(horizontal = 10.dp), 5.dp)
        Text("+" + barDur(p.stop - nowMs), color = Th.sub, fontSize = 14.sp, maxLines = 1, softWrap = false)
    }
    val d = remember(p.desc, p.sub) { dropCredits(p.desc).ifBlank { p.sub } }
    // 6 lignes ; s'il y a plus de texte, il défile très lentement (comme dans le guide).
    if (d.isNotBlank()) SlowDesc(d, Modifier.padding(top = 10.dp).fillMaxWidth().height(115.dp))
}

private val STRIP_W = 160.dp
private val STRIP_GAP = 8.dp
private val STRIP_PAD = 24.dp
private val STRIP_TOP = 14.dp

// Cadre de sélection qui glisse : cadre épais aux couleurs du thème, petit éclat (Sky Glass) et légère lueur autour.
@Composable
private fun StripFrame(a: Float, modifier: Modifier) {
    // Même sélection que la liste « Recent » : cadre plein de la couleur du thème (blanc en High Contrast), détaché de la carte
    // par un petit espace (3 dp), avec une légère lueur autour.
    val fc = if (Th.solidFocus) Th.focusBg else Th.sel
    Box(
        modifier.drawBehind {
            val sw = 2.5.dp.toPx()
            val g = 3.dp.toPx() + sw / 2f
            val r = 10.dp.toPx() + g
            drawRoundRect(
                fc.copy(alpha = a),
                topLeft = androidx.compose.ui.geometry.Offset(-g, -g),
                size = androidx.compose.ui.geometry.Size(size.width + 2 * g, size.height + 2 * g),
                cornerRadius = cornerR(r),
                style = androidx.compose.ui.graphics.drawscope.Stroke(sw)
            )
            for (k in 1..5) {
                val d = g + sw / 2f + k * 1.3.dp.toPx()
                drawRoundRect(
                    fc.copy(alpha = 0.16f * a * (1f - k / 6f)),
                    topLeft = androidx.compose.ui.geometry.Offset(-d, -d),
                    size = androidx.compose.ui.geometry.Size(size.width + 2 * d, size.height + 2 * d),
                    cornerRadius = cornerR(10.dp.toPx() + d),
                    style = androidx.compose.ui.graphics.drawscope.Stroke(1.3.dp.toPx())
                )
            }
        }
    )
}

@Composable
private fun StripTile(ch: Channel, pNow: Prog?, num: Int, showNums: Boolean, focused: Boolean, chosen: Boolean, playing: Boolean, nowMs: Long, modifier: Modifier = Modifier, still: Boolean = true, coming: Prog? = null) {
    // Case « Up next » parcourue : la carte montre ce programme (image, titre), son horaire à la place du nom de la chaîne.
    val p = coming ?: pNow
    val ctx = LocalContext.current
    val shape = RoundedCornerShape(10.dp)
    // Carte choisie : grandit légèrement, le cadre et le fond clair apparaissent en fondu.
    val g by androidx.compose.animation.core.animateFloatAsState(
        if (focused && (still || !Th.tinted)) 1f else 0f, androidx.compose.animation.core.tween(if (!Th.tinted) 260 else if (focused && still) 120 else 60), label = "stripGrow"
    )
    // Plus d'élévation : toutes les cartes au même niveau, même hauteur. Le cadre est dessiné à part (StripFrame) et glisse.
    Column(
        modifier.width(STRIP_W)
            .clip(shape)
            // Fond plus opaque : le texte reste net même sur une image claire ; la carte choisie est plus claire, teintée de la couleur du thème.
            // Effet "verre" aux couleurs du thème : fond en dégradé diagonal (plus clair en haut à gauche, légère teinte
            // de la couleur d'accent), fin liseré clair en dégradé. La carte choisie : fond plus clair + cadre d'accent en fondu.
            // Au repos : comme les tuiles de la liste des chaînes (noir 82 %) ; la carte choisie garde son verre, en fondu.
            // Comme la liste « Recent » : carte choisie sombre (comme les autres), juste teintée de la couleur du thème
            // (blanc en High Contrast) ; le texte reste blanc. Le cadre et sa lueur glissent par-dessus (StripFrame).
            .background(TILE_DARK)
            // Neon : carte choisie en bloc plein (jaune), texte sombre.
            .background(if (Th.tinted) Th.focusBg.copy(alpha = g) else Th.wash(if (Th.solidFocus) Th.focusBg else Th.sel, 0.14f * g))
            .border(
                1.dp,
                Brush.linearGradient(
                    listOf(Th.edge(0.65f * (1f - g)), Th.sel.copy(alpha = 0.38f * (1f - g)), Th.edge(0.24f * (1f - g))),
                    start = androidx.compose.ui.geometry.Offset.Zero, end = androidx.compose.ui.geometry.Offset.Infinite
                ),
                shape
            )
            .padding(bottom = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        // Plus de numéro de chaîne sur les cartes (pas de pavé numérique sur la Shield).
        // Vignette du programme (sinon le logo)
        Box(Modifier.fillMaxWidth().aspectRatio(16f / 9f).background(Th.cardBg)) {
            val pic = p?.icon.orEmpty()
            if (pic.isNotBlank()) {
                val req = remember(pic) {
                    coil.request.ImageRequest.Builder(ctx).data(pic).size(320, 180)
                        .precision(coil.size.Precision.INEXACT).build()
                }
                ProgPic(req, Modifier.fillMaxSize()) { ArtBg(logo = ch.icon, cat = p?.cat.orEmpty(), title = p?.title.orEmpty()) }
                if (ch.icon.isNotBlank()) {
                    CornerShade()
                    EvenLogo(ch.icon, ch.invert, 36.dp, 20.dp, Modifier.align(Alignment.BottomStart).padding(start = 5.dp, bottom = 5.dp))
                }
            } else if (ch.icon.isNotBlank()) {
                EvenLogo(ch.icon, ch.invert, STRIP_W - 32.dp, STRIP_W * 9f / 16f - 24.dp, Modifier.align(Alignment.Center), ax = 0.5f, ay = 0.5f)
            } else {
                Text(niceName(ch.name), color = Th.sub, fontSize = 12.sp, maxLines = 2, textAlign = TextAlign.Center,
                    modifier = Modifier.align(Alignment.Center).padding(8.dp))
            }
            // Chaîne avec replay : pastille fixe en haut à droite de l'image (comme les badges de Sky / Prime Video).
            if (ch.arch > 0) ReplayBadge(Modifier.align(Alignment.TopEnd).padding(top = 5.dp, end = 5.dp))
            if (coming == null && ch.id in RecNow.ids) RecTag(Modifier.align(if (ch.arch > 0) Alignment.TopStart else Alignment.TopEnd).padding(5.dp))
        }
        // Barre d'avancement : en Contraste élevé, sur la carte blanche, elle passe en sombre (sinon blanc sur blanc).
        if (coming != null) Spacer(Modifier.height(4.dp))
        else if (p != null) {
            val hc = Th.tinted && g > 0.5f
            Box(Modifier.fillMaxWidth().height(4.dp).background(if (hc) Color(0x33000000) else Color(0x33FFFFFF))) {
                Box(Modifier.fillMaxHeight().fillMaxWidth(fracOf(p, nowMs)).background(if (hc) Th.focusText else Th.sel))
            }
        } else Spacer(Modifier.height(4.dp))
        // Couleurs du texte. Contraste élevé, carte choisie (blanche) : nom presque noir et gras, titre gris foncé, plus léger.
        val hcF = Th.tinted && g > 0.5f // sinon texte toujours clair (carte choisie sombre, comme « Recent »)
        val nameCol = if (hcF) Th.onFocus else Th.text
        val titleCol = if (hcF) Color(0xFF3A414D) else Th.sub
        // Nom de la chaîne ; la chaîne en cours a les 3 petites barres animées (comme dans la liste des chaînes).
        Row(
            Modifier.fillMaxWidth().padding(top = 5.dp, start = 12.dp, end = 12.dp),
            horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically
        ) {
            CardLine(if (coming != null) "${hm(coming.start)} – ${hm(coming.stop)}" else niceName(ch.name), if (coming != null) Th.sel else nameCol, 14, if (hcF || coming != null) FontWeight.Bold else FontWeight.SemiBold, focused, Modifier.weight(1f, fill = false))
            if (playing && coming == null) {
                Spacer(Modifier.width(6.dp))
                EqBars(if (hcF) Th.focusText else Th.sel)
            }
        }
        // Titre sur une seule ligne, discret.
        CardLine(
            p?.title ?: tr("No guide information"), if (coming != null) Th.text else titleCol, 13, FontWeight.Normal, focused || coming != null,
            Modifier.fillMaxWidth().padding(top = 1.dp, start = 12.dp, end = 12.dp)
        )
    }
}

// Une ligne de texte centrée. Carte choisie : le texte trop long défile lentement une seule fois puis s'arrête ; sinon il est coupé avec "…".
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
private fun CardLine(text: String, col: Color, size: Int, weight: FontWeight, scroll: Boolean, modifier: Modifier) {
    Box(modifier, contentAlignment = Alignment.Center) {
        if (scroll) {
            Text(
                text, color = col, fontSize = size.sp, fontWeight = weight, maxLines = 1, softWrap = false,
                modifier = Modifier.basicMarquee(iterations = 1, initialDelayMillis = 1200, velocity = 30.dp)
            )
        } else {
            Text(
                text, color = col, fontSize = size.sp, fontWeight = weight, maxLines = 1,
                overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth()
            )
        }
    }
}

// Les 3 petites barres animées de la chaîne en cours.
@Composable
private fun EqBars(ec: Color = Th.sel) {
    val eq = androidx.compose.animation.core.rememberInfiniteTransition(label = "eq")
    val e1 by eq.animateFloat(3f, 10f, androidx.compose.animation.core.infiniteRepeatable(androidx.compose.animation.core.tween(420), androidx.compose.animation.core.RepeatMode.Reverse), label = "e1")
    val e2 by eq.animateFloat(10f, 4f, androidx.compose.animation.core.infiniteRepeatable(androidx.compose.animation.core.tween(540), androidx.compose.animation.core.RepeatMode.Reverse), label = "e2")
    val e3 by eq.animateFloat(5f, 10f, androidx.compose.animation.core.infiniteRepeatable(androidx.compose.animation.core.tween(340), androidx.compose.animation.core.RepeatMode.Reverse), label = "e3")
    Row(Modifier.height(10.dp), verticalAlignment = Alignment.Bottom) {
        Box(Modifier.width(2.dp).height(e1.dp).background(ec))
        Spacer(Modifier.width(1.dp))
        Box(Modifier.width(2.dp).height(e2.dp).background(ec))
        Spacer(Modifier.width(1.dp))
        Box(Modifier.width(2.dp).height(e3.dp).background(ec))
    }
}
