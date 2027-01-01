@file:OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class, androidx.compose.ui.ExperimentalComposeUiApi::class)

package com.example.iptvtv

import android.content.Intent
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.ui.graphics.Brush
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.border
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.clickable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.LinearEasing
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.zIndex
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.animation.core.animateFloat
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.focus.focusProperties
import androidx.compose.foundation.focusGroup
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.Tracks
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import coil.compose.AsyncImage
import kotlinx.coroutines.delay
import androidx.compose.foundation.gestures.animateScrollBy
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import java.util.Locale

private val GRAY: Color get() = Th.dark(Color(0xFFB0B8C8))
private val CYAN: Color get() = if (Th.white || Th.tinted) Th.accent else Color(0xFF1EB6E8)
private val GOLD: Color get() = Th.sel

val LocalRowFocused = compositionLocalOf { false }
val LocalRowSel = compositionLocalOf { false }

// Couleur d'un texte dans une ligne : devient sombre quand la barre de sélection blanche est active.
@Composable
fun fcolor(normal: Color, focused: Color = Color(0xFF14213D)): Color =
    (Th.light && LocalThemed.current).let { lt ->
        if (LocalRowFocused.current) Th.mapFocused(focused, lt) else Th.mapNormal(normal, lt)
    }

// Tuile au repos des listes en verre (liste des chaînes, catégories, Up next) : noire, assez transparente pour laisser voir la vidéo.
val TILE_DARK: Color get() = if (Th.deep) Th.cell.copy(alpha = 0.92f) else Th.night(0xD1)   // 82 %
// Fond de la liste des chaînes : plus léger que les autres panneaux, la vidéo reste bien visible derrière.
val CH_BG: Color get() = if (Th.perf) Th.guideBgP else Th.guideBg.copy(alpha = 0.82f)
// Côté infos : le sombre de la liste s'efface vers la droite (vers la vignette du programme), la vidéo y reste bien visible.
val CH_FADE: Brush get() = if (Th.perf) Brush.horizontalGradient(listOf(Th.guideBgP, Th.guideBgP))
    // Neon : voile sombre et léger, les tuiles bleues s'en détachent ; plus soutenu à droite, sous la description.
    else if (Th.deep) Brush.horizontalGradient(0f to Th.night(115), 0.38f to Th.night(140), 0.5f to Th.night(184), 1f to Th.night(173))
    else Brush.horizontalGradient(
        // Voile plus fort à droite (description) : le texte reste lisible même sur une image claire.
        0f to Th.guideBg.copy(alpha = 0.92f), 0.35f to Th.guideBg.copy(alpha = 0.9f),
        0.7f to Th.guideBg.copy(alpha = 0.82f), 1f to Th.guideBg.copy(alpha = 0.7f)
    )

@Composable
fun FocusRow(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    onFocus: () -> Unit = {},
    onLong: (() -> Unit)? = null,
    pad: androidx.compose.ui.unit.Dp = 10.dp,
    corner: androidx.compose.ui.unit.Dp = 8.dp,
    tile: Boolean = false,
    tileColor: Color = Color.Unspecified,
    tileCorner: androidx.compose.ui.unit.Dp = 3.dp,
    tileBorder: Color = GOLD,
    tileVPad: androidx.compose.ui.unit.Dp = 4.dp,
    soft: Boolean = false,
    grow: Boolean = true,
    // glass = cadre "verre" fin (comme les cartes) au lieu du cadre doré.
    glass: Boolean = false,
    // Neon : largeur gardée noire à gauche de la ligne choisie, sous le logo (0 = bloc plein partout).
    logoW: androidx.compose.ui.unit.Dp = 0.dp,
    content: @Composable RowScope.() -> Unit
) {
    var f by remember { mutableStateOf(false) }
    val lt = Th.light && LocalThemed.current
    val fbg = Th.focusBg
    val tcol = if (tileColor != Color.Unspecified) tileColor else Th.tile
    val fired = remember { booleanArrayOf(true) }
    val gk by animateFloatAsState(if (tile && f && grow) 1f else 0f, label = "tileGrow")
    // Caravage : chaque ligne a sa propre forme.
    val tileSh = RoundedCornerShape(tileCorner, handSeed())
    val base = if (!tile) {
        modifier.fillMaxWidth().clip(RoundedCornerShape(corner))
            .background(if (f) fbg else Color.Transparent)
            .then(if (f) Modifier.softEdge(RoundedCornerShape(corner), GOLD, 2.dp) else Modifier)
    } else {
        modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = tileVPad)
            .zIndex(if (f) 1f else 0f)
            .graphicsLayer {
                if (size.width > 0f && size.height > 0f) {
                    val gx = 6.dp.toPx() * gk
                    val gy = 3.dp.toPx() * gk
                    scaleX = (size.width + 2 * gx) / size.width
                    scaleY = (size.height + 2 * gy) / size.height
                }
            }
            // Listes en verre, ligne choisie : comme la liste « Recent » — cadre plein de la couleur du thème (blanc en
            // High Contrast) avec une légère lueur, petit espace (3 dp) puis l'intérieur sombre légèrement teinté.
            // Dessiné avant le clip : la lueur déborde autour de la ligne.
            .then(if (glass && f && Th.atelier) Modifier.artRow(tileSh) else if (glass && f) Modifier.drawBehind {
                val fc = if (Th.solidFocus) Th.focusBg else Th.sel
                val r = tileCorner.toPx() + 3.dp.toPx()
                for (k in 1..5) {
                    val d = k * 1.3.dp.toPx()
                    drawRoundRect(
                        fc.copy(alpha = 0.16f * (1f - k / 6f)),
                        topLeft = androidx.compose.ui.geometry.Offset(-d, -d),
                        size = androidx.compose.ui.geometry.Size(size.width + 2 * d, size.height + 2 * d),
                        cornerRadius = cornerR(r + d),
                        style = androidx.compose.ui.graphics.drawscope.Stroke(1.3.dp.toPx())
                    )
                }
                val sw = 2.5.dp.toPx()
                drawRoundRect(
                    fc, topLeft = androidx.compose.ui.geometry.Offset(sw / 2f, sw / 2f),
                    size = androidx.compose.ui.geometry.Size(size.width - sw, size.height - sw),
                    cornerRadius = cornerR(r - sw / 2f),
                    style = androidx.compose.ui.graphics.drawscope.Stroke(sw)
                )
                val ins = sw + 3.dp.toPx()
                val ir = cornerR((r - ins).coerceAtLeast(2.dp.toPx()))
                val io = androidx.compose.ui.geometry.Offset(ins, ins)
                val isz = androidx.compose.ui.geometry.Size(size.width - 2 * ins, size.height - 2 * ins)
                // Neon : bloc plein, texte sombre.
                if (Th.tinted) {
                    drawRect(Color.Black)
                    val x = logoW.toPx()
                    drawRect(fc, topLeft = androidx.compose.ui.geometry.Offset(x, 0f), size = androidx.compose.ui.geometry.Size(size.width - x, size.height))
                    drawRect(fc, topLeft = androidx.compose.ui.geometry.Offset(sw / 2f, sw / 2f), size = androidx.compose.ui.geometry.Size(size.width - sw, size.height - sw), style = androidx.compose.ui.graphics.drawscope.Stroke(sw))
                    return@drawBehind
                }
                drawRoundRect(TILE_DARK, topLeft = io, size = isz, cornerRadius = ir)
                // White : la ligne choisie est un bloc sombre plein, texte blanc.
                drawRoundRect(if (Th.white) fc else Th.wash(fc, 0.14f), topLeft = io, size = isz, cornerRadius = ir)
            } else Modifier)
            // Sélection des listes en verre : reflet "Sky Glass" (avant le clip, la lueur déborde au-dessus du coin).
            .clip(tileSh)
            // Verre : tuiles au repos presque noires avec le fin liseré des cartes de l'accueil ; la sélection garde le verre.
            .then(if (glass && f) Modifier else Modifier.background(if (f && !soft) fbg else if (glass && !f) TILE_DARK else tcol))
            .then(if (glass && !f) Modifier.glassEdge(tileSh) else Modifier)
            .then(if (f && soft && !glass) Modifier.background(if (Th.light) Color(0x14000000) else Th.lift(0x22)) else Modifier)
            .then(
                if (f && glass) Modifier
                else if (f && tileBorder != Color.Unspecified) Modifier.softEdge(RoundedCornerShape(tileCorner), tileBorder, 2.dp) else Modifier
            )
    }
    Row(
        modifier = base
            .onFocusChanged { f = it.isFocused; if (it.isFocused) onFocus() }
            .onPreviewKeyEvent { if (holdGuard(it)) true else if (onLong == null) false else okLong(it, fired, onClick, onLong) }
            .clickable { onClick() }.padding(pad),
        verticalAlignment = Alignment.CenterVertically
    ) {
        // Listes en verre : la ligne choisie reste sombre, texte clair (pas de couleurs « sélection pleine »).
        CompositionLocalProvider(LocalRowFocused provides (f && ((Th.white || Th.tinted) && glass || !soft && !glass)), LocalRowSel provides f) { content() }
    }
}

@Composable
fun Bar(frac: Float, modifier: Modifier = Modifier, h: androidx.compose.ui.unit.Dp = 8.dp, pic: Boolean = false) {
    if (Th.atelier) { HandLine(frac, modifier.height(h.coerceAtMost(5.dp)), ring = false, thick = 3.2.dp); return }
    val shape = RoundedCornerShape(2.dp)
    val foc = LocalRowFocused.current
    Box(
        modifier.height(h.coerceAtMost(5.dp)).clip(shape)
            .background(if (Th.white && (foc || pic)) Color(0x66FFFFFF) else if (foc || Th.light) Color(0x33000000) else Color(0x33FFFFFF))
    ) {
        // Contraste élevé : sur une ligne sélectionnée (blanche), la barre passe en sombre.
        Box(Modifier.fillMaxWidth(frac).fillMaxHeight().barPaint(if (foc && Th.solidFocus) Th.focusText else if (pic) Th.selPic else Th.bar))
    }
}

fun fracOf(p: Prog, nowMs: Long): Float =
    ((nowMs - p.start).toFloat() / (p.stop - p.start).coerceAtLeast(1L)).coerceIn(0f, 1f)

@Composable
fun Section(t: String) {
    Text(t, color = CYAN, fontSize = 18.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 18.dp, bottom = 6.dp))
}

// ---------------------------------------------------------------------------
// Panneau latéral ouvert avec OK pendant la lecture
// ---------------------------------------------------------------------------
// Texte long : défile automatiquement de haut en bas, puis revient au début.
// Fine barre de progression dorée (liste des chaînes).
@Composable
fun GoldBar(frac: Float, modifier: Modifier = Modifier, h: androidx.compose.ui.unit.Dp = 4.dp, onDark: Boolean = false) {
    val foc = LocalRowFocused.current && !onDark
    Box(modifier.height(h).clip(RoundedCornerShape(2.dp)).background(if (foc && !Th.white) Color(0x33000000) else if (foc) Color(0x4DFFFFFF) else Th.w(0x33))) {
        Box(Modifier.fillMaxWidth(frac).fillMaxHeight().background(if (foc && Th.solidFocus) Th.focusText else GOLD))
    }
}

fun leftText(p: Prog, nowMs: Long): String {
    val m = ((p.stop - nowMs) / 60000).toInt().coerceAtLeast(0)
    return if (m >= 60) "${m / 60} h ${"%02d".format(m % 60)}" else "$m min"
}

@Composable
fun AutoScrollText(
    text: String, modifier: Modifier = Modifier,
    fontSz: androidx.compose.ui.unit.TextUnit = 14.sp, line: androidx.compose.ui.unit.TextUnit = 20.sp,
    speed: Float = 9f
) {
    val st = rememberScrollState()
    val dens = androidx.compose.ui.platform.LocalDensity.current.density
    LaunchedEffect(text) {
        st.scrollTo(0)
        delay(4000)
        while (true) {
            val max = st.maxValue
            if (max > 0) {
                // vitesse lente et constante (dp par seconde)
                val ms = (max / (speed * dens) * 1000f).toInt().coerceAtLeast(3000)
                try {
                    st.animateScrollTo(max, tween(durationMillis = ms, easing = LinearEasing))
                } catch (e: Exception) { if (e is kotlinx.coroutines.CancellationException) throw e }
                delay(4000)
                st.scrollTo(0)
            }
            delay(4000)
        }
    }
    // On n'affiche que des lignes entières : plus de ligne coupée au bord de la zone.
    BoxWithConstraints(modifier) {
        val lineDp = with(androidx.compose.ui.platform.LocalDensity.current) { line.toDp() }
        val n = (maxHeight.value / lineDp.value).toInt()
        val h = if (n >= 1) lineDp * n else maxHeight
        Box(
            Modifier.fillMaxWidth().height(h).clipToBounds()
                .graphicsLayer { compositingStrategy = androidx.compose.ui.graphics.CompositingStrategy.Offscreen }
                .drawWithContent {
                    drawContent()
                    // Petit fondu pendant le défilement
                    val f = (8.dp.toPx() / this.size.height).coerceIn(0.01f, 0.3f)
                    val top = if (st.value > 0) f else 0f
                    drawRect(
                        Brush.verticalGradient(
                            0f to (if (top > 0f) Color.Transparent else Color.Black),
                            (if (top > 0f) top else 0.001f) to Color.Black,
                            (1f - f) to Color.Black,
                            1f to (if (st.value < st.maxValue) Color.Transparent else Color.Black)
                        ),
                        blendMode = androidx.compose.ui.graphics.BlendMode.DstIn
                    )
                }
        ) {
            // Blanc avec une ombre douce : lisible même sur une vidéo claire.
            Text(
                text, color = Th.w, fontSize = fontSz, lineHeight = line,
                style = if (Th.white) androidx.compose.ui.text.TextStyle.Default else androidx.compose.ui.text.TextStyle(shadow = androidx.compose.ui.graphics.Shadow(Color.Black.copy(alpha = 0.85f), androidx.compose.ui.geometry.Offset(0f, 2f), 6f)),
                modifier = Modifier.fillMaxWidth().verticalScroll(st)
            )
        }
    }
}

// Groupe d'où la chaîne en cours a été choisie (OK dans la liste) : la liste s'y rouvre.
object ChanAnchor {
    var chId = -1; var src = ""; var cat = ""
    fun set(c: Channel, s: String, k: String) { chId = c.id; src = s; cat = k }
}

@Composable
fun ChannelPanel(
    all: List<Channel>, sources: List<Source>, current: Channel, epg: Epg, nowMs: Long, focusId: Int, refocus: Int,
    showNums: Boolean, onPick: (Channel) -> Unit, onEdit: (Channel) -> Unit,
    onEditCat: (String) -> Unit = {},
    recs: List<Rec> = emptyList(), remOn: Boolean = false,
    onDvr: (Channel, Prog, String) -> Unit = { _, _, _ -> },
    cfgG: Cfg = Cfg(), country: String = "", onCountry: (String) -> Unit = {},
    onClose: () -> Unit = {}
) {
    var dvrFor by remember { mutableStateOf<Pair<Channel, Prog>?>(null) }
    var selCo by remember { mutableStateOf(country) }
    val onCountryNow by rememberUpdatedState(onCountry)
    val selCoNow by rememberUpdatedState(selCo)
    val countryIn = country
    DisposableEffect(Unit) { onDispose { if (selCoNow != countryIn) onCountryNow(selCoNow) } }
    val allC = remember(all, selCo, cfgG.catCountry) { filterCountry(all, selCo, cfgG) }
    val coList = remember(all, cfgG.catCountry, cfgG.coOrder) { listOf("") + countriesPresent(all, cfgG) }
    // Ouverture : le groupe d'où la chaîne en cours a été choisie (ex. « All »), comme TiviMate / Sparkle ;
    // sinon la catégorie de la chaîne.
    var selSrc by remember { mutableStateOf(current.src) }
    var selCat by remember { mutableStateOf(if (ChanAnchor.chId == current.id && ChanAnchor.src == current.src) ChanAnchor.cat else current.cat) }
    var goList by remember { mutableStateOf(0) }
    // Entrée dans la liste (après le choix d'une catégorie) : tant que la chaîne visée n'a pas la sélection,
    // le focus posé au passage sur une autre ligne (celle à hauteur de la catégorie) n'est pas pris pour la sélection.
    val enterLock = remember { booleanArrayOf(false) }
    fun enterList() { enterLock[0] = true; goList++ }
    var cols by remember { mutableStateOf(false) }
    val catFr = remember { FocusRequester() }
    val catState = rememberLazyListState()
    var inSrc by remember { mutableStateOf(false) }
    val srcFr = remember { FocusRequester() }
    val srcIds = remember(all) { all.map { it.src }.distinct() }
    // Toutes les catégories (de toutes les sources) à la suite : gauche / droite pour changer.
    // « ★ Favorites » en tête des catégories de chaque source qui a au moins un favori.
    val favIds = Favs.ids
    val pairs = remember(allC, favIds) { srcIds.flatMap { s -> val sl = allC.filter { it.src == s }; listOf(s to "") + Favs.cats(sl, sl.map { it.cat }.distinct()).map { s to it } } }
    val openCats = remember(allC, selSrc, favIds) { val sl = allC.filter { it.src == selSrc }; Favs.cats(sl, sl.map { it.cat }.distinct()) }
    // Catégories verrouillées (cadenas), à la fin ; « want » : celle qu'on vient d'ouvrir avec le code.
    val srcCats = openCats + Lock.tags(selCo, openCats)
    var want by remember { mutableStateOf("") }
    // Nombre de chaînes (visibles) par catégorie, affiché en petit à droite dans la colonne des catégories.
    val catCount = remember(allC, selSrc, favIds) { val sl = allC.filter { it.src == selSrc }; sl.groupingBy { it.cat }.eachCount() + (Favs.CAT to Favs.list(sl).size) }
    val allCount = remember(allC, selSrc) { allC.count { it.src == selSrc } }
    // Si la catégorie choisie disparaît (masquée), on passe à sa voisine (la suivante, sinon la précédente).
    val prevCats = remember { arrayOf(srcCats) }
    if (selCat.isNotEmpty() && selCat !in srcCats) {
        val old = prevCats[0]
        val pi = old.indexOf(selCat)
        val nb = if (pi >= 0) (old.drop(pi + 1).firstOrNull { it in srcCats } ?: old.take(pi).lastOrNull { it in srcCats }) else null
        if (nb != null) selCat = nb
    }
    if (selCat.isEmpty() || selCat in srcCats) prevCats[0] = srcCats
    if (pairs.isNotEmpty() && pairs.none { it.first == selSrc && it.second == selCat }) {
        selSrc = pairs.first().first
        selCat = pairs.first().second
    }
    // Pendant qu'on parcourt les catégories, la liste des chaînes n'est recalculée qu'après une courte pause (sinon chaque pas la refiltre).
    var listSrc by remember { mutableStateOf(selSrc) }
    var listCat by remember { mutableStateOf(selCat) }
    LaunchedEffect(selSrc, selCat, cols) {
        if (cols) delay(220)
        listSrc = selSrc
        listCat = selCat
    }
    val list = remember(allC, listSrc, listCat, favIds) {
        if (listCat == Favs.CAT) Favs.list(allC.filter { it.src == listSrc })
        else allC.filter { it.src == listSrc && (listCat.isEmpty() || it.cat == listCat) }
    }
    val numOf = remember(all) { all.withIndex().associate { it.value.id to it.index + 1 } }
    var focused by remember { mutableStateOf(current) }
    var wrapTo by remember { mutableStateOf<Int?>(null) }
    val wrapFrom = remember { arrayOfNulls<Int>(1) }
    val wrapReq = remember { FocusRequester() }
    val wrapScope = rememberCoroutineScope()
    // Catégories : Haut sur la première ligne -> dernière catégorie, Bas sur la dernière -> première ligne.
    var catFoc by remember { mutableStateOf(-1) }
    val catTopReq = remember { FocusRequester() }
    val catLastReq = remember { FocusRequester() }
    // Une sélection par ligne de la colonne des catégories (0 = pays, 1 = toutes les chaînes, 2… = catégories).
    val catReqs = remember { HashMap<Int, FocusRequester>() }
    fun catReq(i: Int) = catReqs.getOrPut(i) { FocusRequester() }
    var upIdx by remember { mutableStateOf(-1) }
    val upState = rememberLazyListState()
    val skipUp = remember { booleanArrayOf(false, false) } // [droite, gauche] : ignorer le prochain KeyUp
    fun cycle(d: Int) {
        if (pairs.isEmpty()) return
        val i = pairs.indexOfFirst { it.first == selSrc && it.second == selCat }.coerceAtLeast(0)
        val n = pairs[(i + d + pairs.size) % pairs.size]
        selSrc = n.first
        selCat = n.second
        upIdx = -1
        enterList()
    }
    val fr = remember { FocusRequester() }
    val idx = list.indexOfFirst { it.id == current.id }.coerceAtLeast(0)
    // Si la chaîne visée a disparu (masquée), on prend sa voisine (la suivante, sinon la précédente), pas la première.
    // Chaîne à sélectionner dans la liste de droite :
    //  1) la chaîne déjà sélectionnée si elle est dans la liste (aller-retour gauche/droite : on ne bouge pas) ;
    //  2) même catégorie mais chaîne masquée : sa voisine ;
    //  3) autre catégorie : la chaîne en cours si elle y est, sinon la première de la liste.
    val listKey = "$listSrc|$listCat"
    val prevList = remember { arrayOf(list) }
    val prevKey = remember { arrayOf(listKey) }
    val sameCat = prevKey[0] == listKey
    if (list.any { it.id == focused.id }) { prevList[0] = list; prevKey[0] = listKey }
    // À l'ouverture du panneau (ou au retour de l'éditeur), la chaîne visée (en cours) passe avant tout :
    // sinon le focus posé par défaut sur une ligne visible serait pris pour la sélection.
    var opening by remember { mutableStateOf(true) }
    // Catégorie où la sélection a été posée : une autre catégorie ne la reprend pas (comme TiviMate / Sky) :
    // elle s'ouvre sur la chaîne en cours si elle y est, sinon sur la première.
    val focKey = remember { arrayOf(listKey) }
    // Chaque nouvelle entrée dans une liste (changement de catégorie, aller-retour) repart de zéro :
    // rien de ce qu'on a parcouru sans OK n'est gardé (chaîne en cours si elle y est, sinon la première).
    val lastKey = remember { arrayOf(listKey) }
    if (lastKey[0] != listKey) { focKey[0] = ""; lastKey[0] = listKey }
    val fid = if (opening && list.any { it.id == focusId }) {
        focusId
    } else if (focKey[0] == listKey && list.any { it.id == focused.id }) {
        focused.id
    } else if (focKey[0] == listKey && sameCat) {
        val old = prevList[0]
        val pi = old.indexOfFirst { it.id == focused.id }
        val ids = list.map { it.id }.toHashSet()
        val nb = if (pi >= 0) (old.drop(pi + 1).firstOrNull { it.id in ids } ?: old.take(pi).lastOrNull { it.id in ids }) else null
        nb?.id ?: (list.firstOrNull()?.id ?: -1)
    } else if (list.any { it.id == focusId }) {
        focusId
    } else {
        list.firstOrNull()?.id ?: -1
    }
    val ls = rememberLazyListState(initialFirstVisibleItemIndex = ListRule.top(idx, list.size))
    // Panneau de droite (description, Up next) : mis à jour 0,18 s après le dernier déplacement.
    // Pendant qu'on fait défiler, la liste glisse sans être freinée par le redessin du panneau.
    var infoId by remember { mutableStateOf(focused.id) }
    LaunchedEffect(focused.id) { delay(180); infoId = focused.id }
    val fc = list.firstOrNull { it.id == infoId } ?: list.firstOrNull { it.id == focused.id } ?: focused
    val fp = epg.now(fc.epgId)
    val ups = remember(fc.epgId, epg, nowMs / 60000L, Th.upList) { epg.upcoming(fc.epgId, if (Th.upList) 60 else 4) }
    LaunchedEffect(fc.id) { try { upState.scrollToItem(0) } catch (e: Exception) { if (e is kotlinx.coroutines.CancellationException) throw e } }
    LaunchedEffect(upIdx) {
        if (upIdx >= 0 && Th.upList) {
            val first = upState.firstVisibleItemIndex
            try {
                if (upIdx < first) upState.animateScrollToItem(upIdx)
                else if (upIdx > first + 4) upState.animateScrollToItem(upIdx - 4)
            } catch (e: Exception) { if (e is kotlinx.coroutines.CancellationException) throw e }
        }
    }
    val shownP: Prog? = if (upIdx in ups.indices) ups[upIdx] else fp
    // Vignettes prêtes d'avance : chaînes voisines (Haut / Bas), puis programmes suivants de la chaîne choisie (comme « La page »).
    val pfCtx = LocalContext.current
    LaunchedEffect(focused.id, list, epg, nowMs / 600_000L) {
        delay(120)
        val i = list.indexOfFirst { it.id == focused.id }
        if (i >= 0) PicPrefetch.run(pfCtx, listNear(list.size, i, i, 3).mapNotNull { epg.now(list[it].epgId)?.icon }.filter { it.isNotBlank() })
    }
    // Descriptions des chaînes voisines traduites d'avance.
    if (Translate.on) LaunchedEffect(focused.id, list, epg, nowMs / 600_000L, Translate.state) {
        delay(120)
        val i = list.indexOfFirst { it.id == focused.id }
        if (i >= 0) Translate.warm(listNear(list.size, i, i, 3).mapNotNull { epg.now(list[it].epgId)?.desc })
    }
    LaunchedEffect(fc.id, upIdx, ups) {
        delay(200)
        PicPrefetch.run(pfCtx, ups.drop((upIdx + 1).coerceAtLeast(0)).take(3).map { it.icon }.filter { it.isNotBlank() })
        Translate.warm(ups.drop((upIdx + 1).coerceAtLeast(0)).take(2).map { it.desc })
    }
    var shown by remember { mutableStateOf(false) }
    val fidNow by rememberUpdatedState(fid)
    val listNow0 by rememberUpdatedState(list)
    // Fait défiler jusqu'à la ligne cible AVANT de lui donner le focus (sinon elle n'est pas composée).
    suspend fun focusTarget() {
        val l = listNow0
        val i = l.indexOfFirst { it.id == fidNow }.coerceAtLeast(0)
        val t = ListRule.top(i, l.size)
        try { ls.scrollToItem(t) } catch (e: Exception) { if (e is kotlinx.coroutines.CancellationException) throw e }
        delay(50)
        try { fr.requestFocus() } catch (ex: Exception) { }
    }
    val colsNow by rememberUpdatedState(cols)
    val srcCatsNow by rememberUpdatedState(srcCats)
    val selCatNow by rememberUpdatedState(selCat)
    LaunchedEffect(refocus) {
        opening = true
        delay(120)
        if (colsNow) {
            // Catégories ouvertes (ex. retour de l'éditeur de catégorie) : le focus reste sur la catégorie courante.
            val ci = if (selCatNow.isEmpty()) 1 else srcCatsNow.indexOf(selCatNow) + 2
            try { catState.scrollToItem(ListRule.top(ci, srcCatsNow.size + 2)) } catch (e: Exception) { if (e is kotlinx.coroutines.CancellationException) throw e }
            delay(60)
            try { catFr.requestFocus() } catch (ex: Exception) { }
        } else {
            focusTarget()
        }
        shown = true
        delay(150)
        opening = false
    }
    LaunchedEffect(wrapTo) {
        if (wrapTo != null) {
            // Plusieurs essais rapprochés : la chaîne visée doit d'abord être affichée après le défilement.
            // On arrête dès que la sélection a quitté la chaîne de départ (sinon elle rebondissait entre La 1, La 2, Antena 3…).
            for (k in 0 until 12) {
                delay(if (k == 0) 60 else 40)
                if (focused.id != wrapFrom[0]) break
                try { wrapReq.requestFocus() } catch (ex: Exception) { }
            }
            wrapTo = null
        }
    }
    LaunchedEffect(want, srcCats) {
        if (want.isNotEmpty() && want in srcCats) { selCat = want; listCat = want; want = ""; cols = false; enterList() }
    }
    LaunchedEffect(goList) {
        if (goList > 0) {
            delay(150)
            focusTarget()
            delay(250)
            enterLock[0] = false
        }
    }
    // La barre de sélection reste vers le milieu (5e ligne) et c'est la liste qui défile ;
    // elle ne descend jusqu'en bas que pour les dernières chaînes.
    val listNow by rememberUpdatedState(list)
    LaunchedEffect(Unit) {
        snapshotFlow { focused.id }.collectLatest { id ->
            val i = listNow.indexOfFirst { it.id == id }
            if (i >= 0) {
                val target = ListRule.top(i, listNow.size, ls.firstVisibleItemIndex)
                if (target != ls.firstVisibleItemIndex || ls.firstVisibleItemScrollOffset != 0) {
                    try {
                        // Glissement doux d'une ligne (au lieu d'un saut) ; saut direct seulement pour les grands écarts.
                        val h = ls.layoutInfo.visibleItemsInfo.firstOrNull()?.size ?: 0
                        val rows = target - ls.firstVisibleItemIndex
                        if (h > 0 && kotlin.math.abs(rows) <= 3) {
                            val d = rows * h.toFloat() - ls.firstVisibleItemScrollOffset
                            ls.animateScrollBy(d, androidx.compose.animation.core.tween(170, easing = androidx.compose.animation.core.FastOutSlowInEasing))
                        } else ls.scrollToItem(target)
                    } catch (e: Exception) { if (e is kotlinx.coroutines.CancellationException) throw e }
                }
            }
        }
    }
    var firstSel by remember { mutableStateOf(true) }
    LaunchedEffect(listSrc, listCat) {
        if (firstSel) firstSel = false else ls.scrollToItem(0)
    }
    Row(
        // Le panneau entier apparaît d'un coup (liste et infos ensemble), sur un seul dégradé continu :
        // plus de ligne de séparation entre la liste et les infos.
        Modifier.fillMaxSize()
            .graphicsLayer { alpha = if (shown) 1f else 0f }
            .background(CH_FADE)
            // Coin en haut à droite (logo, heure, titre) : un voile sombre qui s'efface vers le milieu de l'écran.
            .then(if (Th.perf) Modifier else Modifier.drawBehind {
                drawRect(Brush.radialGradient(
                    0f to Th.night(if (Th.deep) 64 else 153), 0.45f to Th.night(if (Th.deep) 38 else 77), 1f to Color.Transparent,
                    center = androidx.compose.ui.geometry.Offset(size.width, 0f), radius = size.width * 0.55f
                ))
            })
            .onPreviewKeyEvent { ev ->
            val rc = ev.nativeKeyEvent.repeatCount
            if (holdGuard(ev)) {
                true
            } else if (ev.key == Key.Back || ev.key == Key.Escape) {
                if (ev.type == KeyEventType.KeyUp) { if (cols) { cols = false; enterList() } else onClose() }
                true
            } else if (cols) {
                if (ev.key == Key.DirectionRight) {
                    if (ev.type == KeyEventType.KeyDown && rc == 0) {
                        if (inSrc) {
                            // Depuis la colonne des sources : on passe aux catégories (sans fermer le panneau).
                            wrapScope.launch {
                                delay(80)
                                try { catFr.requestFocus() } catch (ex: Exception) {
                                    delay(250)
                                    try { catFr.requestFocus() } catch (ex2: Exception) { }
                                }
                            }
                        } else {
                            // Droite : referme les catégories et affiche le panneau description / Up next.
                            skipUp[0] = true
                            cols = false
                            enterList()
                        }
                    }
                    true
                } else if (ev.key == Key.DirectionLeft) {
                    // Gauche : des catégories vers les sources (s'il y en a plusieurs).
                    if (ev.type == KeyEventType.KeyDown && rc == 0 && !inSrc && srcIds.size > 1) {
                        wrapScope.launch {
                            delay(40)
                            try { srcFr.requestFocus() } catch (ex: Exception) { }
                        }
                    }
                    true
                } else false
            } else if (wrapTo != null && (ev.key == Key.DirectionUp || ev.key == Key.DirectionDown)) {
                // Boucle en cours : la sélection se pose d'abord sur la chaîne visée.
                true
            } else if (ev.type == KeyEventType.KeyDown && upIdx < 0 && list.size > 1 &&
                ((ev.key == Key.DirectionUp && focused.id == list.first().id) ||
                    (ev.key == Key.DirectionDown && focused.id == list.last().id))
            ) {
                // Boucle : première chaîne -> dernière, et inversement.
                // Touche maintenue : la boucle se fait aussi ; la sélection est reposée sur la chaîne visée avant de continuer.
                // Boucle en cours (la chaîne visée n'a pas encore la sélection) : on attend, sans relancer.
                if (wrapTo != null) return@onPreviewKeyEvent true
                val toLast = ev.key == Key.DirectionUp
                wrapFrom[0] = focused.id
                wrapScope.launch {
                    try { ls.scrollToItem(if (toLast) (list.size - ListRule.ROWS).coerceAtLeast(0) else 0) } catch (e: Exception) { if (e is kotlinx.coroutines.CancellationException) throw e }
                    wrapTo = if (toLast) list.last().id else list.first().id
                }
                true
            } else if (ev.type == KeyEventType.KeyDown && upIdx < 0 && (ev.key == Key.DirectionUp || ev.key == Key.DirectionDown)) {
                // Comme TiviMate / Sky : une fois sur la 4e ligne, la liste avance d'une ligne AVANT que la sélection ne bouge,
                // dans la même image : le cadre reste en place et seules les chaînes passent dessous (plus de "saut" en deux temps).
                val i = list.indexOfFirst { it.id == focused.id }
                val to = i + if (ev.key == Key.DirectionDown) 1 else -1
                if (i >= 0 && to in list.indices) {
                    val target = ListRule.top(to, list.size, ls.firstVisibleItemIndex)
                    val h = ls.layoutInfo.visibleItemsInfo.firstOrNull()?.size ?: 0
                    val rows = target - ls.firstVisibleItemIndex
                    if (h > 0 && rows != 0 && kotlin.math.abs(rows) <= 1) ls.dispatchRawDelta(rows * h.toFloat() - ls.firstVisibleItemScrollOffset)
                }
                false
            } else if (upIdx >= 0 && (ev.key == Key.DirectionCenter || ev.key == Key.Enter || ev.key == Key.NumPadEnter)) {
                if (ev.type == KeyEventType.KeyUp && upIdx in ups.indices) dvrFor = Pair(fc, ups[upIdx])
                true
            } else if ((ev.key == Key.DirectionRight || ev.key == Key.DirectionLeft) && ev.type == KeyEventType.KeyUp) {
                val ix = if (ev.key == Key.DirectionRight) 0 else 1
                if (skipUp[ix]) skipUp[ix] = false
                true
            } else if (ev.type != KeyEventType.KeyDown) {
                false
            } else if (upIdx >= 0) {
                if (rc > 0 && !(Th.upList && (ev.key == Key.DirectionDown || ev.key == Key.DirectionUp))) {
                    true
                } else {
                    when (ev.key) {
                        Key.DirectionRight -> {
                            skipUp[0] = true
                            if (!Th.upList && upIdx < ups.size - 1) upIdx++
                            true
                        }
                        Key.DirectionLeft -> {
                            skipUp[1] = true
                            if (Th.upList) upIdx = -1 else upIdx--
                            true
                        }
                        Key.DirectionDown -> {
                            if (Th.upList) {
                                if (upIdx < ups.size - 1) upIdx++
                                true
                            } else {
                                upIdx = -1
                                false
                            }
                        }
                        Key.DirectionUp -> {
                            if (Th.upList) {
                                if (upIdx > 0) upIdx--
                                true
                            } else {
                                upIdx = -1
                                false
                            }
                        }
                        Key.DirectionCenter, Key.Enter, Key.NumPadEnter -> true
                        else -> false
                    }
                }
            } else if (ev.key == Key.DirectionRight) {
                // Droite (appui court) : "Up next".
                if (rc == 0 && infoId != focused.id) { infoId = focused.id; skipUp[0] = true; upIdx = 0 }
                else if (rc == 0 && ups.isNotEmpty()) { skipUp[0] = true; upIdx = 0 }
                true
            } else if (ev.key == Key.DirectionLeft) {
                // Gauche (appui court) : liste des catégories.
                if (rc == 0) { skipUp[1] = true; cols = true }
                true
            } else {
                false
            }
        }
    ) {
        if (cols) {
            LaunchedEffect(Unit) {
                delay(120)
                // La catégorie de la chaîne en cours est amenée à l'écran avant de recevoir le focus.
                val ci = if (selCat.isEmpty()) 1 else srcCats.indexOf(selCat) + 2
                try { catState.scrollToItem(ListRule.top(ci, srcCats.size + 2)) } catch (e: Exception) { if (e is kotlinx.coroutines.CancellationException) throw e }
                delay(60)
                try { catFr.requestFocus() } catch (ex: Exception) { }
            }
            if (srcIds.size > 1) Column(Modifier.width(200.dp).fillMaxHeight().padding(vertical = 8.dp)) {
                BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
                    val rowH2 = maxHeight / ListRule.ROWS
                    LazyColumn(Modifier.fillMaxSize()) {
                        items(srcIds) { sid ->
                            val nm = sources.firstOrNull { it.id == sid || it.name == sid }?.name ?: "Source"
                            FocusRow({ selSrc = sid }, (if (sid == selSrc) Modifier.focusRequester(srcFr) else Modifier).height(rowH2), {
                                inSrc = true
                                selSrc = sid
                                // Première catégorie de cette source dans le pays affiché. (Avant : prise dans tous les pays ; absente d'ici, la liste
                                // revenait à la première source, et il fallait remonter puis redescendre.)
                                if (selCat.isNotEmpty() && allC.none { it.src == sid && it.cat == selCat }) selCat = allC.firstOrNull { it.src == sid }?.cat.orEmpty()
                            }, tile = true, tileColor = Th.cell, tileCorner = 9.dp, tileVPad = 3.dp, soft = !Th.solidFocus, grow = Th.listGrow && !Th.perf, glass = true) {
                                Text(nm, color = fcolor(if (sid == selSrc) Th.w else GRAY), fontSize = 16.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        }
                    }
                }
            }
            // Pas de titres au-dessus des colonnes : le pays est la première ligne, la catégorie ouverte est celle du cadre. Une ligne de plus.
            Column(Modifier.width(220.dp).fillMaxHeight().padding(vertical = 8.dp)) {
                BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
                    val rowH2 = maxHeight / ListRule.ROWS
                    key(selSrc) {
                    LaunchedEffect(selCo) { if (selCo != country) try { catState.scrollToItem(0) } catch (e: Exception) { if (e is kotlinx.coroutines.CancellationException) throw e } }
                    val lastCi = srcCats.size + 1
                    LazyColumn(state = catState, modifier = Modifier.fillMaxSize().onPreviewKeyEvent { ev ->
                        if (ev.type != KeyEventType.KeyDown) false
                        else if (ev.key == Key.DirectionUp && catFoc == 0 && lastCi > 1) {
                            wrapScope.launch {
                                try { catState.scrollToItem((lastCi - 6).coerceAtLeast(0)); delay(60); catLastReq.requestFocus() } catch (e: Exception) { if (e is kotlinx.coroutines.CancellationException) throw e }
                            }
                            true
                        } else if (ev.key == Key.DirectionDown && catFoc == lastCi && lastCi > 1) {
                            wrapScope.launch {
                                try { catState.scrollToItem(0); delay(60); catTopReq.requestFocus() } catch (e: Exception) { if (e is kotlinx.coroutines.CancellationException) throw e }
                            }
                            true
                        } else if ((ev.key == Key.DirectionDown || ev.key == Key.DirectionUp) && catFoc >= 0) {
                            // Comme les catégories des films : la sélection reste sur la 4e ligne et c'est la liste qui défile ;
                            // elle ne descend vers le bas que pour les dernières catégories. Liste courte : voir ListRule.
                            val to = (catFoc + if (ev.key == Key.DirectionDown) 1 else -1).coerceIn(0, lastCi)
                            wrapScope.launch {
                                try { catState.scrollToItem(ListRule.top(to, lastCi + 1, catState.firstVisibleItemIndex)) } catch (e: Exception) { if (e is kotlinx.coroutines.CancellationException) throw e }
                                for (k in 0 until 6) { try { catReq(to).requestFocus(); break } catch (e: Exception) { }; delay(16) }
                            }
                            true
                        } else false
                    }) {
                        item {
                            FocusRow(
                                { if (coList.size > 1) { val ci = coList.indexOf(selCo).coerceAtLeast(0); selCo = coList[(ci + 1) % coList.size] } },
                                Modifier.focusRequester(catTopReq).focusRequester(catReq(0)).height(rowH2),
                                { inSrc = false; catFoc = 0 },
                                tile = true, tileColor = Th.cell, tileCorner = 9.dp, tileVPad = 3.dp, soft = !Th.solidFocus, grow = Th.listGrow && !Th.perf, glass = true
                            ) {
                                // Pays : globe + nom (même style que les barres de catégories).
                                GlobeIcon(fcolor(Th.w), Modifier.size(16.dp))
                                Spacer(Modifier.width(9.dp))
                                Text(countryLabel(selCo), color = fcolor(Th.w), fontSize = 16.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        }
                        item {
                            FocusRow(
                                { cols = false; enterList() },
                                (if (selCat.isEmpty()) Modifier.focusRequester(catFr) else Modifier).focusRequester(catReq(1)).height(rowH2),
                                { inSrc = false; selCat = ""; catFoc = 1 },
                                tile = true, tileColor = Th.cell, tileCorner = 9.dp, tileVPad = 3.dp, soft = !Th.solidFocus, grow = Th.listGrow && !Th.perf, glass = true
                            ) {
                                Text(tr("All channels"), color = fcolor(if (selCat.isEmpty()) Th.w else GRAY), fontSize = 16.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                                CatCount(allCount)
                            }
                        }
                        itemsIndexed(srcCats) { k, cat ->
                            FocusRow(
                                {
                                    if (isLocked(cat)) Lock.gate(true) { want = cat.drop(1) }
                                    else { cols = false; enterList() }
                                },
                                (if (cat == selCat) Modifier.focusRequester(catFr) else Modifier)
                                    .then(if (k == srcCats.size - 1) Modifier.focusRequester(catLastReq) else Modifier).focusRequester(catReq(k + 2)).height(rowH2),
                                { inSrc = false; if (!isLocked(cat)) selCat = cat; catFoc = k + 2 },
                                { if (cat != Favs.CAT && !isLocked(cat)) { if (selCo != country) onCountryNow(selCo); onEditCat(cat) } },
                                tile = true, tileColor = Th.cell, tileCorner = 9.dp, tileVPad = 3.dp, soft = !Th.solidFocus, grow = Th.listGrow && !Th.perf, glass = true
                            ) {
                                if (isLocked(cat)) { LockIcon(fcolor(GRAY), Modifier.size(14.dp)); Spacer(Modifier.width(8.dp)) }
                                Text(if (isLocked(cat)) cat.drop(1) else cat, color = fcolor(if (cat == selCat) Th.w else GRAY), fontSize = 16.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                                if (!isLocked(cat)) CatCount(catCount[cat] ?: 0)
                            }
                        }
                    }
                    }
                }
            }
        }
        Column(
            Modifier.width(450.dp).fillMaxHeight().padding(vertical = 8.dp)
        ) {
            BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
                val rowH = maxHeight / ListRule.ROWS
                LazyColumn(state = ls, modifier = Modifier.fillMaxSize()) {
                    items(list, key = { it.id }) { c ->
                        val pr = epg.now(c.epgId)
                        FocusRow(
                            { FavZap.on = listCat == Favs.CAT; ChanAnchor.set(c, listSrc, listCat); onPick(c) },
                            (if (c.id == wrapTo) Modifier.focusRequester(wrapReq) else if (c.id == fid) Modifier.focusRequester(fr) else Modifier).height(rowH),
                            { if (!enterLock[0] || c.id == fid) { enterLock[0] = false; focused = c; focKey[0] = listKey; upIdx = -1 } },
                            { if (selCo != country) onCountryNow(selCo); onEdit(c) },
                            0.dp, 0.dp, tile = true,
                            // Contraste élevé : ligne choisie blanche, texte sombre et fin cadre verre (comme les cartes et le guide).
                            tileColor = Th.cell, tileCorner = 9.dp, tileBorder = GOLD, tileVPad = 3.dp, soft = !Th.solidFocus, grow = Th.listGrow && !Th.perf,
                            glass = true, logoW = if (showNums) 124.dp else 84.dp
                        ) {
                            val rf = LocalRowSel.current
                            val rfHc = Th.tinted && rf // sinon ligne choisie sombre (style « Recent ») : couleurs claires partout
                            Box(Modifier.fillMaxSize()) {
                            Row(
                                Modifier.fillMaxSize().padding(horizontal = 12.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                if (showNums) {
                                    Text(
                                        "${numOf[c.id] ?: 0}", color = if (Th.tinted) GRAY else fcolor(GRAY, Color(0xFF45557A)), fontSize = 18.sp,
                                        fontWeight = FontWeight.Medium, maxLines = 1,
                                        modifier = Modifier.width(40.dp)
                                    )
                                }
                                // Contraste élevé : fin contour d'ombre autour du logo (ligne choisie blanche : les logos blancs restent visibles).
                                Box(Modifier.size(66.dp, 44.dp).padding(horizontal = 6.dp, vertical = 5.dp)) {
                                    if (c.icon.isNotBlank()) ShadowLogo(c.icon, c.invert, Modifier.fillMaxSize(), halo = Th.solidFocus && !Th.tinted, w = 54.dp, h = 34.dp)
                                    // Favori : petite étoile dans le coin du logo.
                                    if (c.id in Favs.ids) Text("\u2605", color = Th.sel, fontSize = 10.sp, lineHeight = 10.sp, modifier = Modifier.align(Alignment.TopStart).offset(x = (-5).dp, y = (-4).dp))
                                }
                                Column(Modifier.padding(start = 12.dp).weight(1f)) {
                                    // Place gardée pour l'icône replay du coin (le nom ne passe pas dessous).
                                    Row(Modifier.height(19.dp).padding(end = if (c.arch > 0) 16.dp else 0.dp), verticalAlignment = Alignment.CenterVertically) {
                                        Text(
                                            niceName(c.name), color = fcolor(Th.w), fontSize = 17.sp, lineHeight = 19.sp, fontWeight = FontWeight.Bold,
                                            maxLines = 1, softWrap = false,
                                            overflow = if (rf) TextOverflow.Clip else TextOverflow.Ellipsis,
                                            modifier = (if (rf) Modifier.basicMarquee() else Modifier).weight(1f, fill = false)
                                        )
                                        if (c.id == current.id) {
                                            Spacer(Modifier.width(8.dp))
                                            Row(
                                                Modifier.height(15.dp).clip(RoundedCornerShape(8.dp)).background(if (rfHc) Color(0x1F000000) else Th.selTint)
                                                    .padding(horizontal = 6.dp),
                                                verticalAlignment = Alignment.CenterVertically
                                            ) {
                                                val eq = androidx.compose.animation.core.rememberInfiniteTransition(label = "eq")
                                                val e1 by eq.animateFloat(3f, 10f, androidx.compose.animation.core.infiniteRepeatable(androidx.compose.animation.core.tween(420), androidx.compose.animation.core.RepeatMode.Reverse), label = "e1")
                                                val e2 by eq.animateFloat(10f, 4f, androidx.compose.animation.core.infiniteRepeatable(androidx.compose.animation.core.tween(540), androidx.compose.animation.core.RepeatMode.Reverse), label = "e2")
                                                val e3 by eq.animateFloat(5f, 10f, androidx.compose.animation.core.infiniteRepeatable(androidx.compose.animation.core.tween(340), androidx.compose.animation.core.RepeatMode.Reverse), label = "e3")
                                                val ec = if (Th.white && rf) Color(0xFFFFC970) else if (rfHc) Color(0xFF14213D) else GOLD
                                                Row(Modifier.height(10.dp), verticalAlignment = Alignment.Bottom) {
                                                    Box(Modifier.width(2.dp).height(e1.dp).background(ec))
                                                    Spacer(Modifier.width(1.dp))
                                                    Box(Modifier.width(2.dp).height(e2.dp).background(ec))
                                                    Spacer(Modifier.width(1.dp))
                                                    Box(Modifier.width(2.dp).height(e3.dp).background(ec))
                                                }
                                                Text(
                                                    " " + tr("PLAYING"), color = ec, fontSize = 10.sp, lineHeight = 12.sp,
                                                    fontWeight = FontWeight.Bold, letterSpacing = 1.sp, maxLines = 1, softWrap = false
                                                )
                                            }
                                        }
                                        if (c.id in RecNow.ids) RecTag(Modifier.padding(start = 8.dp))
                                    }
                                    Text(
                                        pr?.title ?: "", color = fcolor(GRAY, Color(0xFF45557A)), fontSize = 13.sp, lineHeight = 16.sp,
                                        maxLines = 1, softWrap = false,
                                        overflow = if (rf) TextOverflow.Clip else TextOverflow.Ellipsis,
                                        modifier = if (rf) Modifier.basicMarquee() else Modifier
                                    )
                                    if (pr != null) {
                                        Row(Modifier.fillMaxWidth().height(13.dp).padding(top = 1.dp), verticalAlignment = Alignment.CenterVertically) {
                                            // Fine et un peu en retrait : on lit d'abord les titres.
                                            GoldBar(fracOf(pr, nowMs), Modifier.weight(1f).graphicsLayer { alpha = if (rf) 1f else 0.8f }, 2.dp)
                                            Text(
                                                leftText(pr, nowMs), color = fcolor(GRAY, Color(0xFF45557A)), fontSize = 11.sp, lineHeight = 12.sp,
                                                maxLines = 1, softWrap = false, modifier = Modifier.padding(start = 8.dp)
                                            )
                                        }
                                    }
                                }
                            }
                            // Chaîne avec replay : petite icône fixe dans le coin en haut à droite de la ligne.
                            if (c.arch > 0) ReplayIcon(if (Th.white && rf) Color(0xFFFFC970) else if (rfHc) Color(0xFF14213D) else GOLD, 11.dp, Modifier.align(Alignment.TopEnd).padding(top = 7.dp, end = 10.dp))
                            }
                        }
                    }
                }
            }
        }
        if (!cols) BoxWithConstraints(Modifier.weight(1f).fillMaxHeight()) {
            // Même grille que les tuiles des chaînes (8 dp de marge, 3 dp autour de chaque tuile) : « À suivre » va du haut
            // de la 7e au bas de la 9e.
            val upBoxH = (maxHeight - 16.dp) / ListRule.ROWS * 3 - 6.dp
            Column(Modifier.fillMaxSize().padding(start = 24.dp, end = 24.dp, top = 24.dp, bottom = 11.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(end = 110.dp)) {
                // Avant le logo : aligné avec le titre et « À suivre », et tous les logos partent du même endroit.
                if (shownP != null) {
                    Row(
                        Modifier.clip(RoundedCornerShape(4.dp))
                            // Programme en cours : « NOW » (comme Sky), pastille claire ; « UP NEXT » garde sa couleur.
                            .background(if (upIdx < 0) Th.text.copy(alpha = 0.18f) else Th.selTint)
                            .padding(horizontal = 8.dp, vertical = 3.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            tr(if (upIdx < 0) "NOW" else "UP NEXT"), color = if (upIdx < 0) Th.text else GOLD,
                            fontSize = 11.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.sp, maxLines = 1
                        )
                    }
                    Spacer(Modifier.width(14.dp))
                }
                if (fc.icon.isNotBlank()) {
                    AsyncImage(
                        model = fc.icon, contentDescription = null, colorFilter = invFilter(fc.invert),
                        modifier = Modifier.size(72.dp, 48.dp).logoPlate(), contentScale = ContentScale.Fit,
                        alignment = Alignment.CenterStart
                    )
                }
            }
            Spacer(Modifier.height(12.dp))
            Box(Modifier.weight(1f).fillMaxWidth()) {
                if (shownP == null) {
                    Text(tr("No guide information"), color = GRAY, fontSize = 16.sp)
                } else {
                    val epTxt = remember(shownP) { epLine(shownP.sub, shownP.desc) }
                    Column(Modifier.fillMaxSize()) {
                        Row(Modifier.fillMaxWidth()) {
                            Column(Modifier.weight(1f)) {
                                Text(
                                    shownP.title, color = Th.w, fontSize = 18.sp, fontWeight = FontWeight.Bold,
                                    maxLines = 3, overflow = TextOverflow.Ellipsis
                                )
                                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 6.dp)) {
                                    Text(
                                        "${hm(shownP.start)} - ${hm(shownP.stop)}",
                                        color = Th.dark(Color(0xFFDDE2EA)), fontSize = 14.sp, maxLines = 1, softWrap = false
                                    )
                                    if (upIdx < 0) {
                                        GoldBar(fracOf(shownP, nowMs), Modifier.padding(start = 12.dp).weight(1f), 4.dp, true)
                                        Text(
                                            tr(leftText(shownP, nowMs) + " left"), color = GRAY, fontSize = 13.sp,
                                            maxLines = 1, softWrap = false, modifier = Modifier.padding(start = 10.dp)
                                        )
                                    }
                                }
                                // Saison, épisode et son nom sur la ligne jaune (comme « La page ») ; la catégorie, seule, sur la ligne grise.
                                if (epTxt.isNotBlank()) {
                                    Text(epTxt, color = Th.warm(Th.dark(Color(0xFFFFE9A8))), fontSize = 13.sp, lineHeight = 17.sp, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 3.dp))
                                }
                                val genreLine = shownP.cat
                                if (genreLine.isNotBlank()) {
                                    Text(genreLine, color = GRAY, fontSize = 12.sp, lineHeight = 16.sp, maxLines = 1, modifier = Modifier.padding(top = 2.dp))
                                }
                            }
                            if (shownP.icon.isNotBlank()) {
                                ProgPic(shownP.icon, Modifier.padding(start = 16.dp).width(180.dp).height(101.dp).clip(RoundedCornerShape(6.dp))) { ArtBg(logo = fc.icon, cat = shownP.cat, title = shownP.title) }
                            }
                        }
                        AutoScrollText(
                            translated(shownP.desc).ifBlank { if (epTxt.isBlank()) shownP.sub else "" },
                            Modifier.fillMaxWidth().weight(1f).padding(top = 10.dp, bottom = if (Th.upList) 18.dp else 8.dp),
                            speed = 4.5f
                        )
                    }
                }
            }
            if (ups.isNotEmpty()) {
                val browsing = upIdx >= 0
                val ltUp = Th.light
                val upTxt = if (ltUp) Color(0xFF14213D) else Color.White
                val upSub = if (ltUp) Color(0xFF45557A) else GRAY
                val upGold = if (ltUp) Color(0xFF8A6100) else GOLD
                val boxScale by animateFloatAsState(if (browsing) 1.03f else 1f, label = "upBox")
                Column(
                    Modifier.fillMaxWidth().then(if (Th.upList) Modifier.height(upBoxH) else Modifier).graphicsLayer { scaleX = boxScale; scaleY = boxScale }
                        .clip(RoundedCornerShape(14.dp))
                        // Même fond sombre et même liseré au repos et quand on le parcourt : seul le léger agrandissement le signale.
                        .background(TILE_DARK)
                        .glassEdge(RoundedCornerShape(14.dp)).neonEdge(RoundedCornerShape(14.dp))
                        // Même éclat que le bandeau d'info et les panneaux : coin haut gauche, plus discret en bas à droite.
                        .edgeLight(RoundedCornerShape(14.dp))
                        .padding(horizontal = 12.dp, vertical = if (Th.upList) 6.dp else 12.dp)
                ) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text(tr("Up next"), color = upTxt, fontSize = if (Th.upList) 18.sp else 20.sp, fontWeight = FontWeight.Bold)
                        Spacer(Modifier.weight(1f))
                        if (Th.upList) {
                            val ref = ups.getOrNull(if (upIdx >= 0) upIdx else upState.firstVisibleItemIndex)
                            if (ref != null) {
                                Text(
                                    dayLabel(ref.start, nowMs).uppercase(), color = upGold, fontSize = 14.sp,
                                    fontWeight = FontWeight.Bold, letterSpacing = 1.sp, maxLines = 1, softWrap = false
                                )
                            }
                        } else {
                            Text(
                                tr("OK ON A SHOW · REMIND OR RECORD"), color = upSub, fontSize = 10.sp, letterSpacing = 1.sp,
                                maxLines = 1, softWrap = false
                            )
                        }
                    }
                    Spacer(Modifier.height(if (Th.upList) 2.dp else 8.dp))
                    if (Th.upList) {
                    BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
                    val upRow = maxHeight / 5
                    LazyColumn(state = upState, modifier = Modifier.fillMaxSize()) {
                        itemsIndexed(ups) { i, u ->
                            val sel = i == upIdx
                            val mins = ((u.stop - u.start) / 60000L).toInt()
                            val durTxt = if (mins >= 60) "${mins / 60}h" + (if (mins % 60 > 0) " ${mins % 60}" else "") else "$mins min"
                            val hasR = recs.any { it.id == "${fc.id}_${u.start}_rec" && (it.state == "scheduled" || it.state == "recording") }
                            val hasM = recs.any { it.id == "${fc.id}_${u.start}_rem" && it.state == "scheduled" }
                            Row(
                                Modifier.fillMaxWidth().height(upRow).padding(bottom = 1.dp).clip(RoundedCornerShape(7.dp))
                                    .background(if (sel) (if (Th.solidFocus) Th.focusBg else if (ltUp) Color(0x14000000) else Th.lift(0x22)) else Color.Transparent)
                                    .then(if (sel) Modifier.glassFrame(RoundedCornerShape(7.dp), width = 2.dp) else Modifier)
                                    .padding(horizontal = 8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    "${hm(u.start)} - ${hm(u.stop)}", color = if (sel && Th.solidFocus) Th.focusSub else upGold, fontSize = 14.sp,
                                    fontWeight = FontWeight.Bold, maxLines = 1, softWrap = false
                                )
                                Spacer(Modifier.width(12.dp))
                                Text(
                                    u.title, color = if (sel) (if (Th.solidFocus) Th.focusText else upTxt) else upSub, fontSize = 14.sp,
                                    maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f)
                                )
                                if (hasR) RecMark(fc.id, u, Modifier.padding(start = 8.dp), onLight = sel && Th.solidFocus)
                                if (hasM) UpMark(if (sel && Th.solidFocus) Th.focusText else GOLD, Modifier.padding(start = 8.dp))
                                Spacer(Modifier.width(10.dp))
                                Text(durTxt, color = if (sel && Th.solidFocus) Th.focusSub else upSub, fontSize = 12.sp, maxLines = 1, softWrap = false)
                            }
                        }
                    }
                    }
                    } else {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        ups.forEachIndexed { i, u ->
                            val sel = i == upIdx
                            val chipScale by animateFloatAsState(if (sel) 1.07f else 1f, label = "chip")
                            Column(
                                Modifier.weight(1f).graphicsLayer { scaleX = chipScale; scaleY = chipScale }
                                    .clip(RoundedCornerShape(9.dp))
                                    // High Contrast : la vignette choisie a un fond blanc plein (comme les tuiles du guide)
                                    .background(if (sel) (if (Th.solidFocus) Th.focusBg else if (ltUp) Color(0x14000000) else Th.lift(0x22)) else Color.Transparent)
                                    .then(if (sel) Modifier.glassFrame(RoundedCornerShape(9.dp), width = 2.dp) else Modifier).padding(4.dp)
                            ) {
                                Box(
                                    Modifier.fillMaxWidth().aspectRatio(16f / 9f).clip(RoundedCornerShape(7.dp))
                                        .background(Color(0xFF1B2230))
                                ) {
                                    if (u.icon.isBlank()) ArtBg(logo = fc.icon, cat = u.cat, title = u.title)
                                    if (u.icon.isNotBlank()) {
                                        ProgPic(u.icon, Modifier.fillMaxSize()) { ArtBg(logo = fc.icon, cat = u.cat, title = u.title) }
                                    }
                                }
                                Text(
                                    hm(u.start), color = if (sel && Th.solidFocus) Th.focusSub else upGold,
                                    fontSize = 14.sp, lineHeight = 18.sp, fontWeight = FontWeight.Bold, maxLines = 1
                                )
                                Text(
                                    u.title, color = if (sel) (if (Th.solidFocus) Th.focusText else upTxt) else upSub, fontSize = 13.sp, lineHeight = 17.sp,
                                    minLines = 2, maxLines = 2, overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                        repeat(4 - ups.size) { Spacer(Modifier.weight(1f)) }
                    }
                    }
                }
            }
        }
            Text(hm(nowMs), color = Th.w, fontSize = 20.sp, fontWeight = FontWeight.Bold,
                modifier = Modifier.align(Alignment.TopEnd).padding(top = 12.dp, end = 16.dp))
        }
        val dv = dvrFor
        if (dv != null) {
            DvrMenu(
                dv.first, dv.second, recs, remOn, System.currentTimeMillis(), onDvr,
                onWatch = { dvrFor = null; onPick(dv.first) }, onClose = { dvrFor = null; enterList() }
            )
        }
    }
}

// ---------------------------------------------------------------------------
// Audio et sous-titres
// ---------------------------------------------------------------------------
fun trackLabel(f: Format, n: Int): String {
    val lang = f.language
    val ln = if (lang != null && lang != "und") Locale(lang).displayLanguage else ""
    val parts = listOf(f.label ?: "", ln).filter { it.isNotBlank() }.distinct()
    val base = if (parts.isEmpty()) "Track $n" else parts.joinToString(" · ")
    return if (f.channelCount > 0) "$base (${f.channelCount} ch)" else base
}

@OptIn(UnstableApi::class)
fun resetTracks(exo: ExoPlayer) {
    exo.trackSelectionParameters = exo.trackSelectionParameters.buildUpon()
        .clearOverrides()
        .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false)
        .build()
}

// ---------------------------------------------------------------------------
// Recherche de chaînes
// ---------------------------------------------------------------------------
@Composable
private fun SearchTab(label: String, count: String, sel: Boolean, req: FocusRequester, onFocus: () -> Unit) {
    var f by remember { mutableStateOf(false) }
    // Passer sur un onglet l'ouvre (comme avant) ; même pastille et soulignement que le Replay et le guide.
    Box(
        // Marges courtes : « Enregistrements » et son nombre tiennent sur la ligne.
        Modifier.padding(horizontal = 1.dp).focusRequester(req)
            .onFocusChanged { f = it.isFocused; if (it.isFocused) onFocus() }
            .clickable(remember { androidx.compose.foundation.interaction.MutableInteractionSource() }, null) { onFocus() }
    ) { PillTab(tr(label), sel, f, suffix = count, hPad = 8.dp, follows = false) }
}

@Composable
private fun SearchRow(
    c: Channel?, num: Int, title: String, line1: String, frac: Float?, next: String?,
    live: Boolean, thumb: String, onClick: () -> Unit,
    pv: ExoPlayer? = null, pvReady: Boolean = false, onFocusState: (Boolean) -> Unit = {}, rec: Boolean = false, recNow: Boolean = false
) {
    var f by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(9.dp)
    // Sélection : cadre verre (comme les cartes) ; en Contraste élevé, carte blanche pleine et textes sombres.
    val hc = f && Th.solidFocus
    val tx = if (hc) Th.onFocus else Th.text
    val sb = if (hc) Th.focusSub else Th.sub
    val acc = if (hc) Th.onFocus else Th.sel
    Row(
        Modifier.fillMaxWidth().height(104.dp).clip(shape)
            .background(if (hc) Th.focusBg else Th.cell)
            .then(if (f && !hc) Modifier.background(if (Th.light) Color(0x14000000) else Th.lift(0x22)) else Modifier)
            .then(if (f) Modifier.glassFrame(shape, width = 3.dp) else Modifier)
            .onFocusChanged { f = it.isFocused; onFocusState(it.isFocused) }
            .clickable { onClick() }
            .padding(10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(Modifier.size(150.dp, 84.dp).clip(RoundedCornerShape(8.dp)).background(Th.iconBg)) {
            if (thumb.isBlank()) ArtBg(logo = c?.icon.orEmpty(), title = title)
            if (thumb.isNotBlank()) {
                AsyncImage(model = thumb, contentDescription = null, modifier = Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
            }
            if (pv != null && f) {
                androidx.compose.ui.viewinterop.AndroidView(
                    factory = { cx -> android.view.TextureView(cx).also { tv -> pv.setVideoTextureView(tv) } },
                    modifier = Modifier.fillMaxSize().graphicsLayer { alpha = if (pvReady) 1f else 0f }
                )
            }
            CornerShade()
            Box(
                Modifier.align(Alignment.BottomStart).padding(start = 6.dp, bottom = 8.dp).size(38.dp, 26.dp),
                contentAlignment = Alignment.BottomStart
            ) {
                if (c != null && c.icon.isNotBlank()) {
                    AsyncImage(
                        model = c.icon, contentDescription = null, colorFilter = invFilter(c.invert),
                        modifier = Modifier.fillMaxSize(), contentScale = ContentScale.Fit, alignment = Alignment.BottomStart
                    )
                } else {
                    Text((c?.name ?: "?").take(3), color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                }
            }
            if (live) {
                Box(
                    Modifier.align(Alignment.TopEnd).padding(5.dp).height(10.dp).widthIn(min = 30.dp)
                        .clip(RoundedCornerShape(50)).background(Color.White.copy(alpha = 0.9f)).padding(horizontal = 5.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        tr("NOW"), color = Color(0xFF111111), fontSize = 6.sp, fontWeight = FontWeight.Bold,
                        maxLines = 1, softWrap = false,
                        style = androidx.compose.ui.text.TextStyle(
                            lineHeight = 6.sp,
                            platformStyle = androidx.compose.ui.text.PlatformTextStyle(includeFontPadding = false)
                        )
                    )
                }
            }
            if (frac != null) {
                Box(Modifier.align(Alignment.BottomStart).fillMaxWidth().height(3.dp).background(if (Th.white) Color(0x66FFFFFF) else Th.barTrack)) {
                    Box(Modifier.fillMaxWidth(frac.coerceIn(0f, 1f)).fillMaxHeight().background(Th.selPic))
                }
            }
        }
        Column(Modifier.weight(1f).padding(start = 14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                // Plus de numéro de chaîne (le logo est déjà sur la vignette).
                Text(
                    niceName(c?.name ?: ""), color = if (hc) Th.onFocus else Th.text, fontSize = 16.sp,
                    fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis
                )
            }
            Text(title, color = tx, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (line1.isNotBlank() || frac != null || rec) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (rec) {
                        if (recNow) RecTag(Modifier.padding(end = 6.dp)) else RecRing(Modifier.padding(end = 6.dp), onLight = hc)
                    }
                    Text(line1, color = acc, fontSize = 13.sp, maxLines = 1)
                    if (frac != null) {
                        Box(Modifier.padding(horizontal = 8.dp).weight(1f).height(3.dp).background(if (hc) Color(0x33000000) else Th.barTrack)) {
                            Box(Modifier.fillMaxWidth(frac.coerceIn(0f, 1f)).fillMaxHeight().background(acc))
                        }
                        // Temps restant (au lieu du pourcentage), comme le reste de l'app.
                        if (next != null) Text(next, color = sb, fontSize = 13.sp, maxLines = 1, softWrap = false)
                    }
                }
            }
        }
    }
}

@Composable
fun SearchScreen(
    chans: List<Channel>, epg: Epg, recs: List<Rec>, remOn: Boolean, curId: Int?,
    onPlay: (Channel) -> Unit, onRecs: () -> Unit, onDvr: (Channel, Prog, String) -> Unit,
    over: Boolean = false,   // par-dessus Films / Séries / Football : voile plus léger, l'écran reste visible derrière
    onBack: () -> Unit
) {
    var dvrFor by remember { mutableStateOf<Pair<Channel, Prog>?>(null) }
    val prev = rememberCardPreview(chans, curId)
    var focIdx by remember { mutableStateOf(0) }
    var q by remember { mutableStateOf("") }
    var tab by remember { mutableStateOf(0) }
    val fr = remember { FocusRequester() }
    var ff by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { delay(150); try { fr.requestFocus() } catch (e: Exception) { } }
    // Retour : d'abord le champ de recherche (liste remise en haut, texte, résultats et onglet gardés) ;
    // Retour depuis le champ : on quitte la recherche (comme la recherche des films).
    BackHandler {
        // (La liste reste où elle était : en redescendant, on retrouve la carte quittée.)
        if (!ff) { try { fr.requestFocus() } catch (e: Exception) { onBack() } }
        else onBack()
    }
    val ctx = LocalContext.current
    var listening by remember { mutableStateOf(false) }
    // Note d'une proposition du micro : nombre de chaînes et de programmes du guide qui la contiennent.
    // Index préparé en arrière-plan : il l'était à l'affichage, et l'écran restait figé plus d'une seconde (menu à moitié
    // fermé) avant que la recherche apparaisse. Gardé en mémoire : la recherche suivante l'a tout de suite.
    val idx by produceState(SearchIdx.get(chans, epg.progs), chans, epg.progs) {
        value = SearchIdx.get(chans, epg.progs)
            ?: kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) { SearchIdx.build(chans, epg.progs) }
    }
    val voiceScore: (String) -> Int = { c -> val n = searchNorm(c); if (n.isEmpty()) 0 else idx?.voice?.count { it.contains(n) } ?: 0 }
    val voice = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { r ->
        val s = Voice.pick(r.data?.getStringArrayListExtra(android.speech.RecognizerIntent.EXTRA_RESULTS)) { voiceScore(it) }
        if (!s.isNullOrBlank()) q = s
    }
    val sr = remember {
        if (android.speech.SpeechRecognizer.isRecognitionAvailable(ctx)) android.speech.SpeechRecognizer.createSpeechRecognizer(ctx) else null
    }
    DisposableEffect(Unit) { onDispose { try { sr?.destroy() } catch (e: Exception) { } } }
    // Langue choisie avec la pastille FR / ES / EN (les deux autres en plus, quand le service les accepte).
    fun voiceIntent() = Voice.intent(lang = Voice.lang(ctx))
    val startListen = {
        if (sr == null) {
            try { voice.launch(voiceIntent()) } catch (e: Exception) { }
        } else {
            sr.setRecognitionListener(object : android.speech.RecognitionListener {
                override fun onReadyForSpeech(p: android.os.Bundle?) {}
                override fun onBeginningOfSpeech() {}
                override fun onRmsChanged(v: Float) {}
                override fun onBufferReceived(b: ByteArray?) {}
                override fun onEndOfSpeech() {}
                override fun onError(e: Int) { listening = false }
                override fun onEvent(t: Int, p: android.os.Bundle?) {}
                override fun onPartialResults(b: android.os.Bundle?) {
                    val x = b?.getStringArrayList(android.speech.SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()
                    if (!x.isNullOrBlank()) q = x
                }
                override fun onResults(b: android.os.Bundle?) {
                    // Plusieurs propositions (langues différentes) : on garde celle qui trouve des chaînes ou des programmes.
                    val x = Voice.pick(b?.getStringArrayList(android.speech.SpeechRecognizer.RESULTS_RECOGNITION)) { voiceScore(it) }
                    if (!x.isNullOrBlank()) q = x
                    listening = false
                }
            })
            try { sr.startListening(voiceIntent()); listening = true } catch (e: Exception) { listening = false }
        }
    }
    val permLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        if (ok) startListen()
    }
    // Recherche : textes préparés une seule fois (minuscules, sans accents) ; chaque lettre tapée compare seulement.
    val t = searchNorm(q.trim())
    val chRes = remember(t, idx) {
        val d = idx
        if (t.isEmpty() || d == null) emptyList()
        else d.chans.indices.filter { d.chNorm[it].contains(t) }
            .map { Pair(it + 1, d.chans[it]) }.take(61)
    }
    val prRes = remember(t, idx) {
        val d = idx
        if (t.length < 2 || d == null) emptyList()
        else {
            val now = System.currentTimeMillis()
            val l = ArrayList<Triple<Int, Channel, Prog>>()
            for ((n, r) in d.progs) if (r.third.stop > now && n.contains(t)) l.add(r)
            l.sortBy { it.third.start }
            l.take(61)
        }
    }
    val recRes = remember(t, recs) {
        if (t.isEmpty()) emptyList()
        else recs.filter { it.kind == "rec" && (searchNorm(it.title).contains(t) || searchNorm(it.chName).contains(t)) }.take(61)
    }
    // Au plus 60 résultats affichés ; s'il y en a davantage, le compteur dit "60+".
    fun cnt(n: Int) = if (n > 60) "60+" else "$n"
    val tabReqs = remember { List(3) { FocusRequester() } }
    val resReqs = remember { HashMap<Int, FocusRequester>() }
    fun resReq(i: Int) = resReqs.getOrPut(i) { FocusRequester() }
    val now = System.currentTimeMillis()
    val shape = RoundedCornerShape(8.dp)

    // Par-dessus Films / Football : exactement le voile des Réglages ouverts sur Films (écran assombri de 55 %,
    // puis fondu vers le panneau, sans trait de séparation).
    Row(Modifier.fillMaxSize().then(if (over) Modifier.background(Color.Black.copy(alpha = if (Th.deep) 0.25f else 0.55f)) else Modifier)) {
        Box(Modifier.weight(0.50f).fillMaxHeight().then(
            if (over) Modifier.background(sideVeil())
            else Modifier.background(Th.scrim)))
        Box(Modifier.width(1.dp).fillMaxHeight().rule(if (over) Th.guideBg else Th.divider))
        Column(Modifier.weight(0.50f).fillMaxHeight().background(Th.guideBg).padding(start = 24.dp, end = 24.dp, top = 12.dp, bottom = 10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Row(
                    Modifier.weight(1f).height(42.dp).clip(shape).glass(shape, if (ff) 1f else 0f)
                        .then(if (ff) Modifier.glassFrame(shape, width = 2.dp) else Modifier)
                        .padding(horizontal = 12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    androidx.compose.foundation.Canvas(Modifier.size(18.dp)) {
                        val sw = 2.2.dp.toPx()
                        drawCircle(Th.sub, radius = size.minDimension * 0.34f, center = androidx.compose.ui.geometry.Offset(size.width * 0.42f, size.height * 0.42f), style = androidx.compose.ui.graphics.drawscope.Stroke(sw))
                        drawLine(Th.sub, androidx.compose.ui.geometry.Offset(size.width * 0.66f, size.height * 0.66f), androidx.compose.ui.geometry.Offset(size.width * 0.92f, size.height * 0.92f), sw, androidx.compose.ui.graphics.StrokeCap.Round)
                    }
                    Spacer(Modifier.width(12.dp))
                    androidx.compose.foundation.text.BasicTextField(
                        q, { q = it }, singleLine = true,
                        textStyle = androidx.compose.ui.text.TextStyle(color = Th.text, fontSize = 17.sp),
                        cursorBrush = androidx.compose.ui.graphics.SolidColor(GOLD),
                        // Bas : l'onglet choisi (pas celui qui se trouve juste en dessous au centre).
                        modifier = Modifier.weight(1f).focusRequester(fr).onFocusChanged { ff = it.isFocused }
                            .focusProperties { down = tabReqs[tab] }
                    )
                }
                Spacer(Modifier.width(12.dp))
                var mf by remember { mutableStateOf(false) }
                Box(
                    Modifier.size(42.dp).clip(shape).then(if (listening) Modifier.background(GOLD) else Modifier.glass(shape, if (mf) 1f else 0f))
                        .then(if (mf) Modifier.glassFrame(shape, width = 2.dp) else Modifier)
                        .onFocusChanged { mf = it.isFocused }
                        .focusProperties { down = tabReqs[tab] }
                        .clickable {
                            if (listening) {
                                try { sr?.stopListening() } catch (e: Exception) { }
                                listening = false
                            } else if (androidx.core.content.ContextCompat.checkSelfPermission(ctx, android.Manifest.permission.RECORD_AUDIO) ==
                                android.content.pm.PackageManager.PERMISSION_GRANTED || sr == null
                            ) startListen()
                            else permLauncher.launch(android.Manifest.permission.RECORD_AUDIO)
                        },
                    contentAlignment = Alignment.Center
                ) {
                    androidx.compose.foundation.Canvas(Modifier.size(20.dp)) {
                        val col = if (listening) Color(0xFF14213D) else if (mf) GOLD else Th.text
                        val sw = 2.dp.toPx()
                        drawRoundRect(col, androidx.compose.ui.geometry.Offset(size.width * 0.35f, 0f), androidx.compose.ui.geometry.Size(size.width * 0.3f, size.height * 0.58f), cornerR(size.width * 0.15f))
                        drawArc(col, 0f, 180f, false, androidx.compose.ui.geometry.Offset(size.width * 0.18f, size.height * 0.2f), androidx.compose.ui.geometry.Size(size.width * 0.64f, size.height * 0.55f), style = androidx.compose.ui.graphics.drawscope.Stroke(sw))
                        drawLine(col, androidx.compose.ui.geometry.Offset(size.width * 0.5f, size.height * 0.75f), androidx.compose.ui.geometry.Offset(size.width * 0.5f, size.height * 0.95f), sw)
                    }
                }
                // Langue du micro (FR / ES / EN) : OK passe à la suivante ; gardée pour la prochaine fois (aussi dans le VOD).
                Spacer(Modifier.width(8.dp))
                var lf by remember { mutableStateOf(false) }
                Box(
                    Modifier.height(42.dp).widthIn(min = 46.dp).clip(shape).glass(shape, if (lf) 1f else 0f)
                        .then(if (lf) Modifier.glassFrame(shape, width = 2.dp) else Modifier)
                        .onFocusChanged { lf = it.isFocused }
                        .focusProperties { down = tabReqs[tab] }
                        .clickable { Voice.cycle(ctx) }
                        .padding(horizontal = 10.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(Voice.label(ctx), color = if (lf) GOLD else Th.text, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                }
            }
            Spacer(Modifier.height(10.dp))
            // Barre de pastilles (comme le Replay et le guide) : l'onglet choisi est souligné.
            PillBar(Modifier.wrapContentWidth()) {
                Row {
                    SearchTab("Channels", cnt(chRes.size), tab == 0, tabReqs[0]) { tab = 0 }
                    SearchTab("Programs", cnt(prRes.size), tab == 1, tabReqs[1]) { tab = 1 }
                    SearchTab("Recordings", cnt(recRes.size), tab == 2, tabReqs[2]) { tab = 2 }
                }
            }
            Spacer(Modifier.height(8.dp))
            val empty = when (tab) { 0 -> chRes.isEmpty(); 1 -> prRes.isEmpty(); else -> recRes.isEmpty() }
            if (empty) {
                Spacer(Modifier.weight(1f))
            } else {
                val ls = rememberLazyListState()
                // La sélection reste vers la 2e carte et c'est la liste qui défile (comme dans la liste des chaînes).
                LaunchedEffect(tab, t) { focIdx = 0; try { ls.scrollToItem(0) } catch (e: Exception) { if (e is kotlinx.coroutines.CancellationException) throw e } }
                LaunchedEffect(Unit) {
                    snapshotFlow { focIdx }.collect { i ->
                        val target = (i - 1).coerceAtLeast(0)
                        if (target != ls.firstVisibleItemIndex || ls.firstVisibleItemScrollOffset != 0) {
                            try { ls.scrollToItem(target) } catch (e: Exception) { if (e is kotlinx.coroutines.CancellationException) throw e }
                        }
                    }
                }
                // La hauteur de la liste est un multiple exact de la hauteur d'une carte : aucune carte coupée en haut ni en bas.
                BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
                    // La liste remplit toute la hauteur : une 4e carte apparaît en bas avec un fondu.
                    LazyColumn(
                        Modifier.fillMaxSize()
                            // Haut depuis la première carte : l'onglet choisi.
                            .focusProperties {
                                exit = { d -> if (d == androidx.compose.ui.focus.FocusDirection.Up) tabReqs[tab] else FocusRequester.Default }
                                // En redescendant des onglets : la carte quittée (si elle est à l'écran), pas la plus proche.
                                enter = { if (ls.layoutInfo.visibleItemsInfo.any { it.index == focIdx }) resReq(focIdx) else FocusRequester.Default }
                            }
                            .focusGroup()
                            .graphicsLayer { compositingStrategy = androidx.compose.ui.graphics.CompositingStrategy.Offscreen }
                            .drawWithContent {
                                drawContent()
                                // Fondu seulement s'il reste des résultats en dessous
                                if (ls.canScrollForward) drawRect(
                                    Brush.verticalGradient(
                                        0.78f to Color.Black, 1f to Color.Transparent
                                    ),
                                    blendMode = androidx.compose.ui.graphics.BlendMode.DstIn
                                )
                            },
                        state = ls, verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    when (tab) {
                        // Chaînes : pas de pastille LIVE (toutes les chaînes sont en direct) ; temps restant au lieu du pourcentage.
                        0 -> itemsIndexed(chRes.take(60), key = { _, it -> it.second.id }) { ix, (n, c) ->
                            val p = epg.now(c.epgId)
                            Box(Modifier.focusRequester(resReq(ix))) {
                            SearchRow(
                                c, n, p?.title ?: tr("No information"),
                                if (p != null) "${hm(p.start)} – ${hm(p.stop)}" else "",
                                if (p != null) fracOf(p, now) else null,
                                if (p != null) "+" + barDur(p.stop - now) else null,
                                false, p?.icon ?: "", { onPlay(c) },
                                if (prev.pvId == c.id) prev.player else null, prev.ready, { if (it) focIdx = ix; if (p != null) prev.focus(c.id, it) }
                            )
                            }
                        }
                        1 -> itemsIndexed(prRes.take(60)) { ix, (n, c, p) ->
                            val live = p.start <= now && now < p.stop
                            val day = if (java.text.SimpleDateFormat("yyyyMMdd", Locale.getDefault()).format(java.util.Date(p.start)) ==
                                java.text.SimpleDateFormat("yyyyMMdd", Locale.getDefault()).format(java.util.Date(now))) ""
                                else java.text.SimpleDateFormat("EEE d  ", Lang.loc).format(java.util.Date(p.start))
                            Box(Modifier.focusRequester(resReq(ix))) {
                            SearchRow(
                                c, n, p.title, "$day${hm(p.start)} – ${hm(p.stop)}",
                                if (live) fracOf(p, now) else null, if (live) "+" + barDur(p.stop - now) else null, live, p.icon, { if (live) onPlay(c) else dvrFor = Pair(c, p) },
                                if (live && prev.pvId == c.id) prev.player else null, prev.ready, { if (it) focIdx = ix; if (live) prev.focus(c.id, it) },
                                recs.any { it.id == "${c.id}_${p.start}_rec" && (it.state == "scheduled" || it.state == "recording") },
                                recNow = live && c.id in RecNow.ids
                            )
                            }
                        }
                        else -> itemsIndexed(recRes.take(60), key = { _, it -> it.id }) { ix, r ->
                            // Chaîne d'un autre pays (absente de la liste affichée) ou supprimée : nom et logo gardés avec l'enregistrement.
                            val ch0 = chans.firstOrNull { it.id == r.chId }
                            val c = if (ch0 == null) Channel(r.chId, r.chName, r.logo, "", "") else if (ch0.icon.isBlank() && r.logo.isNotBlank()) ch0.copy(icon = r.logo) else ch0
                            Box(Modifier.focusRequester(resReq(ix))) {
                            SearchRow(
                                c, 0, r.title, "${hm(r.start)} – ${hm(r.stop)}  ·  ${tr(r.state)}",
                                null, null, false, r.thumb, { onRecs() },
                                onFocusState = { if (it) focIdx = ix }
                            )
                            }
                        }
                    }
                }
                }
            }
        }
    }
    val dv = dvrFor
    if (dv != null) {
        DvrMenu(
            dv.first, dv.second, recs, remOn, System.currentTimeMillis(), onDvr,
            onWatch = { dvrFor = null; onPlay(dv.first) }, onClose = { dvrFor = null }
        )
    }
}

// ---------------------------------------------------------------------------
// Guide : une colonne par chaîne (logo, programme en cours, programmes suivants)
// ---------------------------------------------------------------------------

// Cloche du rappel : la même dans les panneaux (VMenuIcon) et à côté d'un programme (UpMark).
fun androidx.compose.ui.graphics.drawscope.DrawScope.bell(col: Color, sw: Float) {
    val w = size.width
    val p = androidx.compose.ui.graphics.Path().apply {
        moveTo(w * 0.14f, w * 0.70f); lineTo(w * 0.86f, w * 0.70f)
        cubicTo(w * 0.74f, w * 0.60f, w * 0.76f, w * 0.48f, w * 0.75f, w * 0.38f)
        cubicTo(w * 0.73f, w * 0.06f, w * 0.27f, w * 0.06f, w * 0.25f, w * 0.38f)
        cubicTo(w * 0.24f, w * 0.48f, w * 0.26f, w * 0.60f, w * 0.14f, w * 0.70f)
        close()
    }
    drawPath(p, col, style = androidx.compose.ui.graphics.drawscope.Stroke(sw, cap = androidx.compose.ui.graphics.StrokeCap.Round))
    drawLine(col, androidx.compose.ui.geometry.Offset(w * 0.43f, w * 0.86f), androidx.compose.ui.geometry.Offset(w * 0.57f, w * 0.86f), sw, androidx.compose.ui.graphics.StrokeCap.Round)
}

// Rappel prévu pour ce programme : petite cloche, sans mot ni cadre (le mot coupait l'heure sur les cartes).
@Composable
fun UpMark(c: Color, modifier: Modifier = Modifier) {
    androidx.compose.foundation.Canvas(modifier.size(14.dp).pencil()) { bell(c, 1.6.dp.toPx()) }
}

// "Today", "Tomorrow" ou "Mon 30 Nov" pour une heure donnée.
fun dayLabel(ms: Long, nowMs: Long): String {
    val c = java.util.Calendar.getInstance()
    c.timeInMillis = nowMs
    val t = c.get(java.util.Calendar.YEAR) * 1000 + c.get(java.util.Calendar.DAY_OF_YEAR)
    c.add(java.util.Calendar.DAY_OF_YEAR, 1)
    val tm = c.get(java.util.Calendar.YEAR) * 1000 + c.get(java.util.Calendar.DAY_OF_YEAR)
    c.timeInMillis = ms
    val d = c.get(java.util.Calendar.YEAR) * 1000 + c.get(java.util.Calendar.DAY_OF_YEAR)
    return when (d) {
        t -> tr("Today")
        tm -> tr("Tomorrow")
        else -> java.text.SimpleDateFormat("EEE d MMM", Lang.loc).format(java.util.Date(ms))
    }
}


// Textes de recherche des chaînes et du guide, préparés une fois (refaits seulement quand le guide ou les chaînes changent).
private object SearchIdx {
    class Data(
        val chans: List<Channel>, val src: Map<String, List<Prog>>,
        val chNorm: List<String>,                                       // noms des chaînes
        val progs: List<Pair<String, Triple<Int, Channel, Prog>>>,      // titres du guide, avec leur chaîne
        val voice: List<String>                                         // noms et titres différents (choix du micro)
    )
    // Libéré par le système si la mémoire manque.
    @Volatile private var last: java.lang.ref.SoftReference<Data>? = null
    fun get(chans: List<Channel>, progs: Map<String, List<Prog>>): Data? = last?.get()?.takeIf { it.chans === chans && it.src === progs }
    fun build(chans: List<Channel>, progs: Map<String, List<Prog>>): Data {
        val names = chans.map { searchNorm(it.name) }
        val byEpg = HashMap<String, Pair<Int, Channel>>()
        chans.forEachIndexed { i, c -> if (c.epgId.isNotBlank() && !byEpg.containsKey(c.epgId)) byEpg[c.epgId] = Pair(i + 1, c) }
        // Le même titre revient des centaines de fois dans un guide : préparé une seule fois.
        val norm = HashMap<String, String>()
        val l = ArrayList<Pair<String, Triple<Int, Channel, Prog>>>()
        for ((id, list) in progs) {
            val ch = byEpg[id]
            for (p in list) {
                val n = norm.getOrPut(p.title) { searchNorm(p.title) }
                if (ch != null) l.add(Pair(n, Triple(ch.first, ch.second, p)))
            }
        }
        return Data(chans, progs, names, l, names + norm.values.toHashSet()).also { last = java.lang.ref.SoftReference(it) }
    }
}

// Texte de recherche : minuscules et sans accents ("Atlántico" -> "atlantico").
private val ACCENTS = Regex("\\p{Mn}+")
fun searchNorm(s: String): String =
    ACCENTS.replace(java.text.Normalizer.normalize(s.lowercase(), java.text.Normalizer.Form.NFD), "")

// Début de ligne "T1" ou "T3 E73" (épisode ajouté par la lecture du guide).
internal val EP_LINE_RX = Regex("^T\\d{1,4}(?: E\\d{1,5})?(?= · |$)")

// Petit nombre atténué à droite d'une catégorie (sombre sur la ligne blanche choisie en Contraste élevé).
@Composable
private fun CatCount(n: Int) {
    val hc = Th.tinted && LocalRowFocused.current // sinon ligne choisie sombre (style « Recent »)
    Text("$n", color = if (hc) Th.focusSub else Th.sub, fontSize = 13.sp, maxLines = 1, softWrap = false, modifier = Modifier.padding(start = 8.dp))
}
