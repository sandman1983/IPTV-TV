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
    // (Nouvelle catégorie : la rangée glisse en douceur jusqu'à la chaîne de départ.)
    LaunchedEffect(selIdx, cat) {
        if (selIdx >= 0) try { ls.animateScrollToItem((selIdx - 2).coerceAtLeast(0)) } catch (e: Exception) { if (e is kotlinx.coroutines.CancellationException) throw e }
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
        try { cs.animateScrollToItem((chipIdx - 2).coerceAtLeast(0)) } catch (e: Exception) { if (e is kotlinx.coroutines.CancellationException) throw e }
    }
    // Catégorie choisie : la chaîne en cours si elle en fait partie (comme Sky / TiviMate), sinon la première.
    fun startOf(c: String): Int = listFor(c).let { l -> if (l.any { it.id == current.id }) current.id else l.firstOrNull()?.id ?: Int.MIN_VALUE }
    // Comme le guide : la catégorie s'ouvre quand on s'y pose (0,3 s), sans OK ; les chaînes repartent de la première.
    // Le pays reste sur OK (il change la liste des catégories). OK sur une catégorie descend sur les chaînes.
    LaunchedEffect(chipIdx, inCats) {
        if (!inCats) return@LaunchedEffect
        val c = chips.getOrNull(chipIdx) ?: return@LaunchedEffect
        if (c == "#co" || c == cat) return@LaunchedEffect
        delay(300)
        cat = c
        selId = startOf(c)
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
                            selId = startOf(c)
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
                    if (!inCats) { chipIdx = chipOfCat(); enterCats[0] = true; inCats = true }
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
        // Fondu comme le Replay : l'écran s'assombrit à gauche et en bas pour lire les infos ; la vidéo reste visible en haut à droite.
        val base = Th.bgBottom
        Box(Modifier.fillMaxSize().background(Brush.horizontalGradient(0f to base.copy(alpha = 0.98f), 0.32f to base.copy(alpha = 0.91f), 0.51f to base.copy(alpha = 0.64f), 0.69f to base.copy(alpha = 0.25f), 0.87f to base.copy(alpha = 0.06f), 1f to Color.Transparent)))
        // Coin haut gauche (derrière les infos) encore un peu plus sombre, qui s'estompe en arc de cercle.
        Box(Modifier.fillMaxSize().drawBehind {
            drawRect(Brush.radialGradient(
                0f to base.copy(alpha = 0.60f), 0.45f to base.copy(alpha = 0.35f), 0.75f to base.copy(alpha = 0.10f), 1f to Color.Transparent,
                center = androidx.compose.ui.geometry.Offset.Zero, radius = size.width * 0.67f
            ))
        })
        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0f to base.copy(alpha = 0.30f), 0.20f to Color.Transparent, 0.46f to base.copy(alpha = 0.22f), 0.60f to base.copy(alpha = 0.68f), 0.75f to base.copy(alpha = 0.88f), 1f to base.copy(alpha = 0.96f))))
        // Infos de la chaîne choisie en haut à gauche (même place que dans le Replay).
        list.getOrNull(selIdx)?.let { sc ->
            Column(Modifier.align(Alignment.TopStart).padding(start = 48.dp, top = 42.dp).width(400.dp)) {
                StripHero(sc, epg.now(sc.epgId), numOf[sc.id] ?: 0, showNums, sc.id == current.id, nowMs)
            }
        }
        Column(
            Modifier.align(Alignment.BottomStart).fillMaxWidth()
                // Les cartes ont déjà leur fond : l'ombre reste légère derrière elles et ne fonce que sous les catégories.
                .background(Brush.verticalGradient(0f to Color.Transparent, 0.55f to Color.Transparent, 0.8f to Th.ovMid, 1f to Th.ovEnd))
                .padding(top = 34.dp, bottom = 14.dp)
        ) {
            val rowFs by androidx.compose.animation.core.animateFloatAsState(if (ls.canScrollBackward) 1f else 0f, label = "rowFs")
            val rowFe by androidx.compose.animation.core.animateFloatAsState(if (ls.canScrollForward) 1f else 0f, label = "rowFe")
            LazyRow(
                state = ls,
                // Bords gauche et droit en fondu : la carte coupée au bord s'efface au lieu d'être tranchée net.
                modifier = Modifier.fillMaxWidth()
                    .graphicsLayer { compositingStrategy = androidx.compose.ui.graphics.CompositingStrategy.Offscreen }
                    .drawWithContent {
                        drawContent()
                        // Fondu seulement du côté où il reste des cartes : au bout de la liste, la carte est nette.
                        if (rowFs > 0.01f || rowFe > 0.01f) {
                            val e = 56.dp.toPx() / size.width
                            drawRect(
                                Brush.horizontalGradient(
                                    0f to Color.Black.copy(alpha = 1f - rowFs), e to Color.Black,
                                    1f - e to Color.Black, 1f to Color.Black.copy(alpha = 1f - rowFe)
                                ),
                                blendMode = androidx.compose.ui.graphics.BlendMode.DstIn
                            )
                        }
                    },
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                // Marge en haut : la carte choisie grandit vers le haut sans être coupée.
                contentPadding = PaddingValues(start = 24.dp, end = 24.dp, top = 42.dp, bottom = 16.dp),
                verticalAlignment = Alignment.Bottom
            ) {
                itemsIndexed(list, key = { _, ch -> ch.id }) { i, ch ->
                    StripTile(ch, epg.now(ch.epgId), numOf[ch.id] ?: 0, showNums, i == selIdx && !inCats, i == selIdx, ch.id == current.id, nowMs)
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
                            PillTab(if (c.isEmpty()) "All" else c, c == cat, inCats && i == chipIdx, active = inCats)
                        }
                    }
                }
            }
        }
    }
}

// Haut de l'écran, comme l'accueil : logo + chaîne, titre, horaire avec barre, puis la description qui défile lentement.
@Composable
private fun StripHero(ch: Channel, p: Prog?, num: Int, showNums: Boolean, playing: Boolean, nowMs: Long) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        if (ch.icon.isNotBlank()) {
            AsyncImage(
                model = ch.icon, contentDescription = null, colorFilter = invFilter(ch.invert),
                modifier = Modifier.padding(end = 10.dp).size(56.dp, 30.dp), contentScale = ContentScale.Fit
            )
        }
        OutlinedName(niceName(ch.name), 16.sp, Modifier.weight(1f, fill = false))
        if (ch.arch > 0) ReplayIcon(Th.sel, 12.dp, Modifier.padding(start = 8.dp))
        if (playing) {
            Spacer(Modifier.width(10.dp))
            EqBars()
        }
    }
    Text(
        p?.title?.ifBlank { null } ?: "No guide information", color = if (p != null) Th.text else Th.sub, fontSize = 20.sp, fontWeight = FontWeight.Bold,
        maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 2.dp)
    )
    if (p == null) return
    Row(Modifier.width(250.dp).padding(top = 2.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(hm(p.start), color = Th.sub, fontSize = 14.sp)
        Bar(fracOf(p, nowMs), Modifier.weight(1f).padding(horizontal = 10.dp), 5.dp)
        Text("+${((p.stop - nowMs) / 60000L).coerceAtLeast(0L)} min", color = Th.sub, fontSize = 14.sp, maxLines = 1, softWrap = false)
    }
    val d = remember(p.desc, p.sub) { dropCredits(p.desc).ifBlank { p.sub } }
    // 6 lignes ; s'il y a plus de texte, il défile très lentement (comme dans le guide).
    if (d.isNotBlank()) SlowDesc(d, Modifier.padding(top = 10.dp).fillMaxWidth().height(115.dp))
}

@Composable
private fun StripTile(ch: Channel, p: Prog?, num: Int, showNums: Boolean, focused: Boolean, chosen: Boolean, playing: Boolean, nowMs: Long) {
    val ctx = LocalContext.current
    val shape = RoundedCornerShape(10.dp)
    // Carte choisie : grandit légèrement, le cadre et le fond clair apparaissent en fondu.
    val g by androidx.compose.animation.core.animateFloatAsState(
        if (focused) 1f else 0f, androidx.compose.animation.core.tween(180), label = "stripGrow"
    )
    // Élévation comme les cartes du Replay : la carte grandit de 12 % vers le haut (pied fixe).
    val sc by androidx.compose.animation.core.animateFloatAsState(if (focused) 1.05f else 1f, label = "stripElev")
    Column(
        Modifier.width(160.dp)
            .zIndex(if (focused) 1f else 0f)
            // Soulevée : la carte grandit, monte au-dessus de la rangée et projette une ombre en dessous.
            .graphicsLayer {
                scaleX = sc; scaleY = sc
                transformOrigin = androidx.compose.ui.graphics.TransformOrigin(0.5f, 1f)
                translationY = -10.dp.toPx() * g
                shadowElevation = 18.dp.toPx() * g
                this.shape = shape
                clip = false
            }
            // La carte choisie est un peu plus haute (comme sur la capture) ; 5 cartes et demie à l'écran.
            .padding(top = if (chosen) 0.dp else 8.dp)
            // Carte choisie : reflet "Sky Glass" (en fondu), avant le clip pour que la lueur déborde au-dessus du coin.
            .then(if (Th.shine) Modifier.shine(shape, g, width = 3.dp) else Modifier)
            .clip(shape)
            // Fond plus opaque : le texte reste net même sur une image claire ; la carte choisie est plus claire, teintée de la couleur du thème.
            // Effet "verre" aux couleurs du thème : fond en dégradé diagonal (plus clair en haut à gauche, légère teinte
            // de la couleur d'accent), fin liseré clair en dégradé. La carte choisie : fond plus clair + cadre d'accent en fondu.
            // Au repos : comme les tuiles de la liste des chaînes (noir 82 %) ; la carte choisie garde son verre, en fondu.
            .background(TILE_DARK)
            .then(if (g > 0.01f) Modifier.background(
                Brush.linearGradient(
                    listOf(
                        androidx.compose.ui.graphics.lerp(Th.cellLive, Th.sel, 0.10f).copy(alpha = 0.88f * g),
                        Th.cell.copy(alpha = 0.92f * g)
                    ),
                    start = androidx.compose.ui.geometry.Offset.Zero, end = androidx.compose.ui.geometry.Offset.Infinite
                )
            ) else Modifier)
            .background(Th.selTint.copy(alpha = Th.selTint.alpha * g))
            // High Contrast : la carte choisie devient blanche (comme les tuiles du guide), en fondu
            .then(if (Th.solidFocus) Modifier.background(Th.focusBg.copy(alpha = g)) else Modifier)
            .background(Color.White.copy(alpha = 0.06f * g))
            .border(
                1.dp,
                Brush.linearGradient(
                    // Liseré un peu plus marqué : chaque carte se détache du fond sombre.
                    listOf(Color.White.copy(alpha = 0.65f * (1f - g)), Th.sel.copy(alpha = 0.38f * (1f - g)), Color.White.copy(alpha = 0.24f * (1f - g))),
                    start = androidx.compose.ui.geometry.Offset.Zero, end = androidx.compose.ui.geometry.Offset.Infinite
                ),
                shape
            )
            // Carte choisie : reflet "verre" en haut, puis cadre épais en dégradé (couleur du thème avec un reflet clair).
            .then(if (g > 0.01f) Modifier.background(Brush.verticalGradient(0f to Color.White.copy(alpha = 0.14f * g), 0.35f to Color.Transparent)) else Modifier)
            // Carte choisie : cadre épais en dégradé (couleur du thème) ; le petit éclat est dessiné par-dessus (shine).
            .then(
                if (g > 0.01f) Modifier.border(
                    3.dp,
                    Brush.linearGradient(
                        if (Th.solidFocus) listOf(Color(0xFF6E7C92).copy(alpha = g), Color(0xFFDCE3EE).copy(alpha = g), Color(0xFF55627A).copy(alpha = g), Color(0xFFAEB9C9).copy(alpha = g))
                        else listOf(Th.sel.copy(alpha = g), androidx.compose.ui.graphics.lerp(Th.sel, Color.White, 0.65f).copy(alpha = g), Th.sel.copy(alpha = g), androidx.compose.ui.graphics.lerp(Th.sel, Color.White, 0.35f).copy(alpha = g)),
                        start = androidx.compose.ui.geometry.Offset.Zero, end = androidx.compose.ui.geometry.Offset.Infinite
                    ),
                    shape
                ) else Modifier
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
            // Chaîne avec replay : pastille fixe en haut à droite de l'image (comme les badges de Sky / Prime Video).
            if (ch.arch > 0) ReplayBadge(Modifier.align(Alignment.TopEnd).padding(top = 5.dp, end = 5.dp))
        }
        // Barre d'avancement : en Contraste élevé, sur la carte blanche, elle passe en sombre (sinon blanc sur blanc).
        if (p != null) {
            val hc = focused && Th.solidFocus
            Box(Modifier.fillMaxWidth().height(4.dp).background(if (hc) Color(0x33000000) else Color(0x33FFFFFF))) {
                Box(Modifier.fillMaxHeight().fillMaxWidth(fracOf(p, nowMs)).background(if (hc) Th.focusText else Th.sel))
            }
        } else Spacer(Modifier.height(4.dp))
        // Couleurs du texte. Contraste élevé, carte choisie (blanche) : nom presque noir et gras, titre gris foncé, plus léger.
        val hcF = focused && Th.solidFocus
        val nameCol = if (hcF) Color(0xFF0E1116) else Th.text
        val titleCol = if (hcF) Color(0xFF3A414D) else Th.sub
        // Nom de la chaîne ; la chaîne en cours a les 3 petites barres animées (comme dans la liste des chaînes).
        Row(
            Modifier.fillMaxWidth().padding(top = 5.dp, start = 12.dp, end = 12.dp),
            horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically
        ) {
            CardLine(niceName(ch.name), nameCol, 14, if (hcF) FontWeight.Bold else FontWeight.SemiBold, focused, Modifier.weight(1f, fill = false))
            if (playing) {
                Spacer(Modifier.width(6.dp))
                EqBars()
            }
        }
        // Titre sur une seule ligne, discret.
        CardLine(
            p?.title ?: "No guide information", titleCol, 13, FontWeight.Normal, focused,
            Modifier.fillMaxWidth().padding(top = 1.dp, start = 12.dp, end = 12.dp)
        )
    }
}

// Une ligne de texte centrée. Carte choisie : le texte trop long défile lentement ; sinon il est coupé avec "…".
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
private fun CardLine(text: String, col: Color, size: Int, weight: FontWeight, scroll: Boolean, modifier: Modifier) {
    Box(modifier, contentAlignment = Alignment.Center) {
        if (scroll) {
            Text(
                text, color = col, fontSize = size.sp, fontWeight = weight, maxLines = 1, softWrap = false,
                modifier = Modifier.basicMarquee(iterations = Int.MAX_VALUE, initialDelayMillis = 1200, velocity = 30.dp)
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
private fun EqBars() {
    val eq = androidx.compose.animation.core.rememberInfiniteTransition(label = "eq")
    val e1 by eq.animateFloat(3f, 10f, androidx.compose.animation.core.infiniteRepeatable(androidx.compose.animation.core.tween(420), androidx.compose.animation.core.RepeatMode.Reverse), label = "e1")
    val e2 by eq.animateFloat(10f, 4f, androidx.compose.animation.core.infiniteRepeatable(androidx.compose.animation.core.tween(540), androidx.compose.animation.core.RepeatMode.Reverse), label = "e2")
    val e3 by eq.animateFloat(5f, 10f, androidx.compose.animation.core.infiniteRepeatable(androidx.compose.animation.core.tween(340), androidx.compose.animation.core.RepeatMode.Reverse), label = "e3")
    val ec = Th.sel
    Row(Modifier.height(10.dp), verticalAlignment = Alignment.Bottom) {
        Box(Modifier.width(2.dp).height(e1.dp).background(ec))
        Spacer(Modifier.width(1.dp))
        Box(Modifier.width(2.dp).height(e2.dp).background(ec))
        Spacer(Modifier.width(1.dp))
        Box(Modifier.width(2.dp).height(e3.dp).background(ec))
    }
}
