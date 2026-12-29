@file:OptIn(ExperimentalFoundationApi::class, androidx.compose.ui.ExperimentalComposeUiApi::class)

package com.example.iptvtv

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.foundation.gestures.animateScrollBy
import kotlinx.coroutines.flow.collectLatest
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.zIndex
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.foundation.focusGroup
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

// ---------------------------------------------------------------------------
// Mini player : s'affiche au-dessus de la vidéo (programme en cours + rangée de chaînes)
// ---------------------------------------------------------------------------
private val M_GRAY: Color get() = Th.sub

// Icônes dessinées : 0 pause, 1 lecture, 2 audio (haut-parleur), 3 sous-titres (CC), 4 liste, 5 guide, 6 langue (globe)
@Composable
private fun CtrlIcon(kind: Int, col: Color, modifier: Modifier = Modifier) {
    androidx.compose.foundation.Canvas(modifier.size(16.dp).pencil()) {
        val w = size.width
        val h = size.height
        val sw = 1.8.dp.toPx()
        val O = { x: Float, y: Float -> androidx.compose.ui.geometry.Offset(x, y) }
        val S = { x: Float, y: Float -> androidx.compose.ui.geometry.Size(x, y) }
        when (kind) {
            0 -> {
                drawRect(col, O(w * 0.18f, h * 0.1f), S(w * 0.24f, h * 0.8f))
                drawRect(col, O(w * 0.58f, h * 0.1f), S(w * 0.24f, h * 0.8f))
            }
            1 -> {
                val p = androidx.compose.ui.graphics.Path()
                p.moveTo(w * 0.22f, h * 0.08f); p.lineTo(w * 0.92f, h * 0.5f); p.lineTo(w * 0.22f, h * 0.92f); p.close()
                drawPath(p, col)
            }
            2 -> {
                val p = androidx.compose.ui.graphics.Path()
                p.moveTo(0f, h * 0.38f); p.lineTo(w * 0.22f, h * 0.38f); p.lineTo(w * 0.48f, h * 0.14f)
                p.lineTo(w * 0.48f, h * 0.86f); p.lineTo(w * 0.22f, h * 0.62f); p.lineTo(0f, h * 0.62f); p.close()
                drawPath(p, col)
                val st = androidx.compose.ui.graphics.drawscope.Stroke(sw, cap = androidx.compose.ui.graphics.StrokeCap.Round)
                drawArc(col, -45f, 90f, false, O(w * 0.34f, h * 0.28f), S(w * 0.4f, h * 0.44f), style = st)
                drawArc(col, -50f, 100f, false, O(w * 0.26f, h * 0.1f), S(w * 0.68f, h * 0.8f), style = st)
            }
            4 -> {
                // Liste des chaînes : 3 points + 3 lignes
                for (i in 0 until 3) {
                    val y = h * (0.2f + 0.3f * i)
                    drawCircle(col, sw * 0.75f, O(w * 0.1f, y))
                    drawLine(col, O(w * 0.3f, y), O(w * 0.95f, y), sw, androidx.compose.ui.graphics.StrokeCap.Round)
                }
            }
            5 -> {
                // Guide : grille (petit carré + barre longue, 3 rangées)
                for (i in 0 until 3) {
                    val y = h * (0.08f + 0.31f * i)
                    drawRect(col, O(0f, y), S(w * 0.24f, h * 0.22f))
                    drawRect(col, O(w * 0.34f, y), S(w * 0.66f, h * 0.22f))
                }
            }
            7 -> {
                // Depuis le début : barre + triangle vers la gauche (⏮)
                drawRect(col, O(w * 0.12f, h * 0.12f), S(w * 0.16f, h * 0.76f))
                val p = androidx.compose.ui.graphics.Path()
                p.moveTo(w * 0.88f, h * 0.12f); p.lineTo(w * 0.3f, h * 0.5f); p.lineTo(w * 0.88f, h * 0.88f); p.close()
                drawPath(p, col)
            }
            8 -> {
                // Versions : deux écrans superposés (comme « Sources »)
                val st = androidx.compose.ui.graphics.drawscope.Stroke(sw * 0.9f, cap = androidx.compose.ui.graphics.StrokeCap.Round)
                drawRoundRect(col, O(w * 0.30f, h * 0.06f), S(w * 0.64f, h * 0.50f), cornerR(2.5.dp.toPx()), style = st)
                drawRoundRect(col, O(w * 0.06f, h * 0.38f), S(w * 0.64f, h * 0.50f), cornerR(2.5.dp.toPx()))
            }
            6 -> {
                // Options de lecture (audio, sous-titres, image) : trois réglettes avec curseurs
                for ((y, x) in listOf(0.2f to 0.68f, 0.5f to 0.32f, 0.8f to 0.58f)) {
                    drawLine(col, O(w * 0.06f, h * y), O(w * 0.94f, h * y), sw * 0.9f, androidx.compose.ui.graphics.StrokeCap.Round)
                    drawCircle(col, w * 0.12f, O(w * x, h * y))
                }
            }
            else -> {
                val st = androidx.compose.ui.graphics.drawscope.Stroke(sw, cap = androidx.compose.ui.graphics.StrokeCap.Round)
                drawRoundRect(col, O(sw / 2, h * 0.14f), S(w - sw, h * 0.72f), cornerR(3.dp.toPx()), style = st)
                drawArc(col, 40f, 280f, false, O(w * 0.2f, h * 0.34f), S(w * 0.26f, h * 0.32f), style = st)
                drawArc(col, 40f, 280f, false, O(w * 0.56f, h * 0.34f), S(w * 0.26f, h * 0.32f), style = st)
            }
        }
    }
}

// Petit badge « In your VOD » (le programme en cours est aussi dans les films / séries) : contour fin, couleur du thème.
@Composable
fun VodBadge(modifier: Modifier = Modifier) {
    Text(
        // Même famille que la pastille NOW (forme, hauteur, taille du texte) : contour de la couleur du thème, la plus visible des deux.
        tr("IN YOUR VOD"), color = Th.sel, fontSize = 10.sp, lineHeight = 12.sp, fontWeight = FontWeight.Bold, maxLines = 1, softWrap = false,
        modifier = modifier.softEdge(RoundedCornerShape(50), Th.sel).padding(horizontal = 8.dp, vertical = 2.dp)
    )
}

// Bouton « From the start » du mini lecteur (comme Sky / Google TV) : ouvre le titre dans Films / Séries.
@Composable
private fun VodBtn(selected: Boolean, onClick: () -> Unit) {
    val sh = buttonSh(17.dp)
    Row(
        Modifier.height(34.dp).clip(sh)
            .then(if (selected) Modifier.background(pillFill()).cloth(true).glassFrame(sh, width = 2.dp) else Modifier.glass(sh, 0f))
            .clickable { onClick() }
            .padding(horizontal = 14.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        CtrlIcon(0, if (selected) pillInk() else Th.text)
        Spacer(Modifier.width(6.dp))
        Text(tr("From the start"), color = if (selected) pillInk() else Th.text, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, softWrap = false)
    }
}

// Bouton rond avec icône ; la sélection est pilotée par le clavier (état "sel"), pas par le focus Compose.
@Composable
private fun CtrlCircle(kind: Int, selected: Boolean, onClick: () -> Unit) {
    Box(
        Modifier.size(34.dp).clip(Round)
            // Sélection : pastille du thème + cadre verre (blanc plein en Contraste élevé), comme le reste de l'app.
            .then(if (selected) Modifier.background(pillFill()).cloth(true).glassFrame(Round, width = 2.dp) else Modifier.glass(Round, 0f))
            .clickable { onClick() },
        contentAlignment = Alignment.Center
    ) {
        CtrlIcon(kind, if (selected) pillInk() else Th.text)
    }
}

// Bouton du mini lecteur à re-sélectionner quand on y revient (0 liste des chaînes, 1 guide).
object MiniNav { var sel = 0; var noTs = false }

@Composable
fun MiniPlayer(
    channels: List<Channel>, c: Channel, epg: Epg, nowMs: Long,
    isPlaying: () -> Boolean, onToggle: () -> Unit,
    onGuide: () -> Unit, onKey: () -> Unit,
    onList: () -> Unit, onZapDir: (Int) -> Unit,
    onTracks: () -> Unit = {},
    onClose: () -> Unit = {},
    // Replay : la chaîne en a-t-elle, position regardée (0 = direct), touches ⏪ ⏩ (sens, répétition).
    canTs: Boolean = false, tsPos: Long = 0L, onTsKey: (Int, Int) -> Unit = { _, _ -> },
    // Qualité, images/s et débit (ex. "FHD · 50 fps · 6.2 Mb/s"), en petit à droite des horaires.
    stats: String = "",
    // Programme en cours trouvé dans les films / séries : titre (pour le badge) et ouverture de sa page.
    vodTitle: String? = null, onVod: () -> Unit = {},
    // Autres versions de la chaîne : bouton « Versions » (seulement s'il y en a).
    hasVersions: Boolean = false, onVersions: () -> Unit = {}
) {
    DarkZone()
    // En replay, le programme affiché est celui qu'on regarde (pas forcément celui du direct).
    val p = if (tsPos > 0L) (epg.progs[c.epgId]?.lastOrNull { it.start <= tsPos && tsPos < it.stop } ?: epg.now(c.epgId)) else epg.now(c.epgId)
    val rootFr = remember { FocusRequester() }
    // Boutons : 0 liste des chaînes, 1 guide (grille), 2 lecture/pause, 3 versions (s'il y en a), 4 réglages (audio + sous-titres).
    // À l'ouverture la sélection est sur la liste des chaînes : OK une 2e fois l'ouvre.
    var sel by remember { mutableStateOf(MiniNav.sel.also { MiniNav.sel = 0 }) }
    // ⏪ ⏩ sur une chaîne sans replay : court message sous la barre.
    var noTsMsg by remember { mutableStateOf(MiniNav.noTs.also { MiniNav.noTs = false }) }
    LaunchedEffect(noTsMsg) { if (noTsMsg) { delay(2500); noTsMsg = false } }
    // Icône ⏯ toujours à jour (relue à chaque affichage, même si la pause a été faite ailleurs).
    val playing = isPlaying()
    // « From the start » disparu (programme changé) alors qu'il était choisi : la sélection passe sur la liste des chaînes.
    val startShown = vodTitle != null && p?.title == vodTitle
    LaunchedEffect(startShown) { if (!startShown && sel == -1) sel = 0 }
    LaunchedEffect(hasVersions) { if (!hasVersions && sel == 3) sel = 4 }
    LaunchedEffect(Unit) {
        delay(60)
        try { rootFr.requestFocus() } catch (ex: Exception) { }
    }
    fun press(i: Int) {
        when (i) {
            -1 -> onVod()
            0 -> onList()
            1 -> onGuide()
            2 -> onToggle()
            3 -> onVersions()
            else -> onTracks()
        }
    }
    Box(
        Modifier.fillMaxSize().onPreviewKeyEvent {
            onKey()
            val down = it.type == KeyEventType.KeyDown
            val k = it.key
            if (k == Key.Back || k == Key.Escape) {
                if (it.type == KeyEventType.KeyUp) onClose()
                true
            } else if (k == Key.DirectionLeft) {
                // -1 : bouton « From the start » (à gauche), seulement s'il est affiché.
                if (down) { var n = sel - 1; if (n == 3 && !hasVersions) n = 2; sel = n.coerceAtLeast(if (vodTitle != null && p?.title == vodTitle) -1 else 0) }
                true
            } else if (k == Key.DirectionRight) {
                if (down) { var n = sel + 1; if (n == 3 && !hasVersions) n = 4; sel = n.coerceAtMost(4) }
                true
            } else if (k == Key.DirectionUp || k == Key.ChannelUp) {
                // Haut / Bas : zapping normal (le mini lecteur se ferme, la barre de zapping s'affiche).
                if (down) onZapDir(1)
                true
            } else if (k == Key.DirectionDown || k == Key.ChannelDown) {
                if (down) onZapDir(-1)
                true
            } else if (k == Key.DirectionCenter || k == Key.Enter || k == Key.NumPadEnter) {
                if (it.type == KeyEventType.KeyUp) press(sel)
                true
            } else if (k == Key.MediaRewind || k == Key.MediaFastForward) {
                // Touches de la télécommande : ⏪ −1 min, ⏩ +1 min (maintenu : 5 min).
                if (down) {
                    if (canTs) onTsKey(if (k == Key.MediaRewind) -1 else 1, it.nativeKeyEvent.repeatCount)
                    else if (it.nativeKeyEvent.repeatCount == 0) { noTsMsg = true; onKey() }
                }
                true
            } else if (k == Key.MediaPlayPause || k == Key.MediaPlay || k == Key.MediaPause) {
                if (down && it.nativeKeyEvent.repeatCount == 0) onToggle()
                true
            } else {
                false
            }
        }.focusRequester(rootFr).focusable()
    ) {
        Box(Modifier.align(Alignment.BottomStart).fillMaxWidth()) {
            val numC = channels.indexOfFirst { it.id == c.id } + 1
            val liveNow = p != null && p.start <= nowMs && nowMs < p.stop && !(tsPos > 0L && tsPos < nowMs - 30000L)
            PlayBar(
                c, numC, p, liveNow, nowMs, stats.split(" · ").filter { it.isNotBlank() }, vodTitle != null && p?.title == vodTitle,
                canTs, tsPos, noTsMsg
            ) {
                // Côté droit : boutons avec leur nom (à la place de la carte NEXT du bandeau d'info).
                // 8 dp plus bas : même espace (16 dp) en haut et à droite, le dernier bouton suit l'arrondi du coin.
                // 16 dp de plus à gauche : le nom sous le premier bouton (« From the start », plus large que lui)
                // ne touche jamais un titre long, qui s'arrête avant avec « … ».
                Row(Modifier.padding(start = 16.dp, top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    if (vodTitle != null && p?.title == vodTitle) {
                        LabelBtn(7, "From the start", sel == -1) { sel = -1; press(-1) }
                        Spacer(Modifier.width(8.dp))
                    }
                    LabelBtn(4, "Channel list", sel == 0) { sel = 0; press(0) }
                    Spacer(Modifier.width(8.dp))
                    LabelBtn(5, "Guide", sel == 1) { sel = 1; press(1) }
                    Spacer(Modifier.width(8.dp))
                    LabelBtn(if (playing) 0 else 1, if (playing) "Pause" else "Play", sel == 2) { sel = 2; press(2) }
                    Spacer(Modifier.width(8.dp))
                    if (hasVersions) {
                        LabelBtn(8, "Versions", sel == 3) { sel = 3; press(3) }
                        Spacer(Modifier.width(8.dp))
                    }
                    LabelBtn(6, "Settings", sel == 4) { sel = 4; press(4) }
                }
            }
        }
    }
}

// ---------------------------------------------------------------------------
// Guide graphique (grille horaire)
// ---------------------------------------------------------------------------
// Catégorie choisie dans le guide : conservée quand on revient du lecteur.
object GuideState {
    var cat: String = ""
    // Guide quitté pour un autre écran (Réglages, Recherche…) : on le retrouve tel quel au retour.
    // (Pas quand on lance une chaîne : au retour du lecteur, le guide revient sur la chaîne en cours.)
    var keep = false
    var kCat = ""; var kCh = Int.MIN_VALUE; var kProg = 0L; var kIdx = 0; var kOff = 0; var kH = 0
    // Retour du VOD ouvert depuis le guide (« Watch in VOD ») : le guide revient tel quel, sur le programme quitté.
    var fromVod = false
}

// Largeur d'une minute dans la grille : 2 h 30 visibles à l'écran (les très longs programmes restent lisibles).
private const val DPM = 4.4f

// Programmes très courts (moins de 6 min, ex. dessins animés de 1-2 min) : trop étroits pour être lus, ils se
// recouvraient. Les programmes courts qui se suivent sont regroupés en une seule tuile "N short programmes" ;
// sa description liste chaque programme avec son heure.
private const val SHORT_MS = 6 * 60000L
internal fun mergeShorts(l: List<Prog>): List<Prog> {
    if (l.none { it.stop - it.start < SHORT_MS }) return l
    val out = ArrayList<Prog>(l.size)
    var i = 0
    while (i < l.size) {
        val p = l[i]
        if (p.stop - p.start >= SHORT_MS) { out.add(p); i++; continue }
        var j = i
        while (j + 1 < l.size && l[j + 1].stop - l[j + 1].start < SHORT_MS && l[j + 1].start <= l[j].stop + 60000L) j++
        if (j == i) { out.add(p); i++; continue }
        val g = l.subList(i, j + 1)
        val same = g.all { it.title == p.title }
        out.add(
            Prog(
                title = if (same) p.title else tr("${g.size} short programmes"),
                sub = "", cat = p.cat, icon = g.firstOrNull { it.icon.isNotBlank() }?.icon ?: "",
                start = p.start, stop = g.last().stop,
                desc = g.joinToString("\n") { hm(it.start) + "  " + it.title }
            )
        )
        i = j + 1
    }
    return out
}
private const val TOTAL_MIN = 2160

// Réglage Guides › Days ahead : combien de programmes à venir sont gardés (heures ; 0 = tout le guide, 30 jours au plus).
object GuideDays {
    val CHOICES = listOf(36, 72, 120, 168, 0)
    var hours by mutableStateOf(168)
    fun load(ctx: android.content.Context) { hours = ctx.getSharedPreferences("guide_days", 0).getInt("h", 168) }
    fun set(ctx: android.content.Context, h: Int) { hours = h; ctx.getSharedPreferences("guide_days", 0).edit().putInt("h", h).apply() }
    val aheadMs: Long get() = (if (hours <= 0) 30 * 24 else hours) * 3600000L
    fun label(h: Int): String = when (h) { 0 -> "All"; 36 -> "1.5 days"; else -> "${h / 24} days" }
}
// Colonne des chaînes : numéro, logo et nom.
private val LW = 236.dp
private val ACCENT: Color get() = Th.sel
private val G_GOLD: Color get() = Th.sel

@Composable
private fun GChip(label: String, selected: Boolean, onLong: (() -> Unit)? = null, req: FocusRequester? = null, onFocused: () -> Unit = {}, active: Boolean = true, onBlur: () -> Unit = {}, bar: BarGlide? = null, locked: Boolean = false, onClick: () -> Unit) {
    var f by remember { mutableStateOf(false) }
    val fired = remember { booleanArrayOf(true) }
    Box(
        Modifier.zIndex(if (f) 1f else 0f)
            .then(if (bar != null) ownBarScroll(bar) else Modifier)
            .onFocusChanged { val was = f; f = it.isFocused; if (it.isFocused) onFocused() else if (was) onBlur() }
            .then(if (req != null) Modifier.focusRequester(req) else Modifier)
            .onPreviewKeyEvent { if (onLong == null) false else okLong(it, fired, onClick, onLong) }
            .clickable(remember { androidx.compose.foundation.interaction.MutableInteractionSource() }, null) { onClick() }
            .padding(horizontal = 2.dp)
    ) {
        // Barre de verre : la catégorie choisie est une pastille pleine de la couleur du thème.
        PillTab(label, selected, f, active = active,
            leading = if (locked) ({ LockIcon(if (f) pillInk() else Th.text.copy(alpha = 0.72f), Modifier.size(13.dp)) }) else null)
    }
}

// Onglet pays de la barre du guide : globe + nom, puis un fin séparateur. OK : pays suivant.
@Composable
private fun GCountry(label: String, onClick: () -> Unit) {
    var f by remember { mutableStateOf(false) }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(
            Modifier.zIndex(if (f) 1f else 0f)
                .onFocusChanged { f = it.isFocused }
                .clickable(remember { androidx.compose.foundation.interaction.MutableInteractionSource() }, null) { onClick() }
                .padding(horizontal = 2.dp)
        ) { PillTab(label, false, f, globe = true) }
        PillDivider()
    }
}

// Icône replay sur une image : petit disque sombre, lisible même sur une vignette claire.
@Composable
fun ReplayBadge(modifier: Modifier = Modifier) {
    Box(modifier.size(20.dp).clip(Round).background(Color(0xA6000000)).then(if (Th.atelier) Modifier.artRest(Round) else Modifier), contentAlignment = Alignment.Center) {
        ReplayIcon(Th.selPic, 11.dp)
    }
}

@Composable
fun ReplayIcon(col: Color, s: Dp, modifier: Modifier = Modifier) {
    androidx.compose.foundation.Canvas(modifier.size(s).pencil()) {
        val sw = size.minDimension * 0.15f
        val r = size.minDimension / 2f - sw
        val c = center
        drawArc(
            col, startAngle = 270f, sweepAngle = 290f, useCenter = false,
            topLeft = androidx.compose.ui.geometry.Offset(c.x - r, c.y - r),
            size = androidx.compose.ui.geometry.Size(r * 2f, r * 2f),
            style = androidx.compose.ui.graphics.drawscope.Stroke(sw, cap = androidx.compose.ui.graphics.StrokeCap.Round)
        )
        val top = c.y - r
        val path = androidx.compose.ui.graphics.Path().apply {
            moveTo(c.x - r * 0.55f, top)
            lineTo(c.x + r * 0.1f, top - r * 0.45f)
            lineTo(c.x + r * 0.1f, top + r * 0.45f)
            close()
        }
        drawPath(path, col)
    }
}

// Une main par programme : la même tuile garde toujours son trait.
private fun tileSeed(p: Prog?): Int = if (p == null) 5 else (((p.start / 60000L) % 9973L).toInt() * 13 + p.title.length) % 997

@Composable
private fun GBlock(
    p: Prog?, x: Dp, w: Dp, nowMs: Long, req: FocusRequester?, mark: String,
    onSel: () -> Unit, onPlay: () -> Unit, onLong: () -> Unit, vod: Boolean = false, scroll: () -> Int = { 0 }
) {
    // Tuile coupée à gauche (grille défilée vers la droite) : le titre reste lisible au bord visible (« titre collant »,
    // comme TiviMate / Sky Q), précédé d'un petit ‹ (« a commencé plus tôt »).
    val xPx = with(LocalDensity.current) { x.roundToPx() }
    val cutLeft by remember(xPx) { derivedStateOf { scroll() > xPx + 2 } }
    var f by remember { mutableStateOf(false) }
    val fired = remember { booleanArrayOf(true) }
    val live = p != null && p.start <= nowMs && nowMs < p.stop
    val past = p != null && p.stop <= nowMs
    // Défilement du titre seulement si on reste sur la tuile (évite l'animation pendant un appui long Haut/Bas).
    var marq by remember { mutableStateOf(false) }
    LaunchedEffect(f) {
        marq = false
        if (f) { delay(600); marq = true }
    }
    Box(
        Modifier.offset(x = x).width(w).fillMaxHeight().padding(horizontal = 3.dp, vertical = 4.dp)
            .zIndex(if (f) 1f else 0f)
            // Caravage : sa propre tuile, dessinée à la main (Craft.kt).
            .then(if (Th.atelier) Modifier.artTile(RoundedCornerShape(9.dp, tileSeed(p)), live, f) else Modifier
            // La tuile choisie ne grandit plus (elle recouvrait la case de la chaîne) : cadre et couleur suffisent, comme TiviMate.
            .clip(RoundedCornerShape(9.dp))
            // Tuiles sombres légèrement translucides (couleur du thème) : la vidéo se devine à peine, le texte reste net.
            // Couleurs du thème (gris, noir ou bleu nuit) assez opaques pour que le thème se voie malgré la vidéo.
            // Fond uni aux couleurs du thème + fin liseré clair du style "verre".
            .background(if (live) Th.cellLive.copy(alpha = 0.97f) else (if (Th.white) Color(0xFFDDE1E7) else Th.cell).copy(alpha = 0.96f))
            .glassEdge(RoundedCornerShape(9.dp), if (f) 1f else 0f)
            .then(if (live) Modifier.background(Th.wash(G_GOLD, 0.13f)) else Modifier)
            // Trois niveaux de clarté : à venir sombre, en cours moyen, choisi nettement plus clair (pas seulement le cadre doré).
            .then(if (f) Modifier.background(if (Th.solidFocus) Th.focusBg else if (Th.atelier) Th.sel.copy(alpha = 0.20f) else Color(0x5CFFFFFF)) else Modifier)
            // Tuile choisie : même cadre "verre" que la carte choisie de la liste horizontale (reflet en haut + cadre fin en dégradé).
            .then(if (f && !Th.atelier) Modifier.background(Brush.verticalGradient(0f to Color.White.copy(alpha = 0.14f), 0.45f to Color.Transparent)) else Modifier)
            .then(
                if (f && Th.atelier) Modifier.artFrame(RoundedCornerShape(9.dp))
                else if (f) Modifier.border(
                    3.dp,
                    Brush.linearGradient(
                        if (Th.solidFocus) Th.rim
                        else listOf(Th.sel, androidx.compose.ui.graphics.lerp(Th.sel, Color.White, 0.65f), Th.sel, androidx.compose.ui.graphics.lerp(Th.sel, Color.White, 0.35f)),
                        start = androidx.compose.ui.geometry.Offset.Zero, end = androidx.compose.ui.geometry.Offset.Infinite
                    ),
                    RoundedCornerShape(9.dp)
                ) else Modifier
            ))
            .then(if (req != null) Modifier.focusRequester(req) else Modifier)
            .onFocusChanged { f = it.isFocused; if (it.isFocused) onSel() }
            .onPreviewKeyEvent { okLong(it, fired, onPlay, onLong) }
            .clickable { onPlay() }
            .padding(horizontal = 10.dp),
        contentAlignment = Alignment.CenterStart
    ) {
        // Disponible dans le VOD : petite icône ▶ au bout de la tuile (Lecture sur la télécommande ouvre sa page).
        if (vod && w > 60.dp) Box(
            Modifier.align(Alignment.CenterEnd).size(18.dp).clip(CircleShape)
                .background(if (f && Th.solidFocus) (if (Th.white) Color(0x40FFFFFF) else Color(0x33000000)) else Th.w(0x40)),
            contentAlignment = Alignment.Center
        ) {
            // Triangle dessiné (le caractère ▶ n'est pas centré dans sa police) ; léger décalage à droite pour le centre optique.
            val tc = if (f && Th.solidFocus) Th.onFocus else Th.text
            Box(Modifier.size(8.dp).drawBehind {
                val w = size.width; val h = size.height; val dx = w * 0.08f
                val p = androidx.compose.ui.graphics.Path().apply { moveTo(w * 0.12f + dx, 0f); lineTo(w * 0.12f + dx, h); lineTo(w + dx, h / 2f); close() }
                drawPath(p, tc)
            })
        }
        Column(
            Modifier.padding(end = if (vod && w > 60.dp) 22.dp else 0.dp).layout { m, c ->
                // Décalage lu à la mise en page : suit le défilement image par image ; le titre se raccourcit (…) pour tenir
                // dans la partie visible de la tuile.
                val want = (scroll() - xPx).coerceIn(0, c.maxWidth)
                val pl = m.measure(c.copy(minWidth = 0, maxWidth = (c.maxWidth - want).coerceAtLeast(0)))
                val sh = want.coerceAtMost((c.maxWidth - pl.width).coerceAtLeast(0))
                layout(pl.width, pl.height) { pl.place(sh, 0) }
            },
            verticalArrangement = Arrangement.Center
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (cutLeft) Text("‹", color = if (f && Th.solidFocus) Th.onFocus else M_GRAY, fontSize = 15.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(end = 5.dp))
                if (mark == "R") {
                    // Replay disponible
                    ReplayIcon(if (f && Th.solidFocus) Th.focusText else Th.sel, 12.dp, Modifier.padding(end = 6.dp))
                } else if (mark == "REC") {
                    RecTag(Modifier.padding(end = 7.dp))
                } else if (mark == "●") {
                    // Enregistrement programmé : anneau vide, immobile (seul ce qui s'enregistre bouge).
                    RecRing(Modifier.padding(end = 6.dp), onLight = f && Th.solidFocus)
                }
                Text(
                    (if (mark.isNotEmpty() && mark != "●" && mark != "R" && mark != "REC") "$mark " else "") + (p?.title ?: tr("No information")),
                    // Tuile choisie en Contraste élevé : texte presque noir et gras (comme la carte choisie). Pas de défilement.
                    color = if (f && Th.solidFocus) Th.onFocus else if (past && !f) M_GRAY else Th.text,
                    fontSize = 14.sp, fontWeight = if (f) FontWeight.ExtraBold else FontWeight.Bold, maxLines = 1, softWrap = false,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false)
                )
            }
            // Heures retirées des tuiles (elles sont dans les détails en haut) : le titre est centré verticalement.
        }
    }
}

// Détails du programme sélectionné, en haut du guide (vignette à gauche, textes à droite).
@Composable
private fun DetailTop(selProvider: () -> Pair<Channel, Prog?>?, nowMs: Long) {
    val live = selProvider()
    var shown by remember { mutableStateOf(live) }
    LaunchedEffect(live) {
        if (shown != live) { delay(150); shown = live }
    }
    val sp = shown
    // Voile sombre derrière les détails : le texte reste lisible quelle que soit l'image de la vidéo.
    Row(
        // Détails sur 2 lignes de description : bande plus basse, vignette plus petite, une chaîne de plus dans la grille.
        Modifier.fillMaxWidth().height(132.dp)
            .background(Brush.horizontalGradient(0f to Th.night(0xCC), 0.7f to Th.night(0x99), 1f to Th.night(0x33)))
            .padding(start = 24.dp, end = 24.dp, top = 6.dp, bottom = 10.dp)
    ) {
        if (sp == null) return@Row
        val sch = sp.first
        val pr = sp.second
        Box(Modifier.fillMaxHeight().aspectRatio(16f / 9f).clip(RoundedCornerShape(10.dp))) {
            if (pr == null || pr.icon.isBlank()) ArtBg(logo = sch.icon, cat = pr?.cat.orEmpty(), title = pr?.title.orEmpty())
            if (pr != null && pr.icon.isNotBlank()) {
                ProgPic(pr.icon, Modifier.fillMaxSize()) { ArtBg(logo = sch.icon, cat = pr.cat, title = pr.title) }
            }
        }
        Spacer(Modifier.width(18.dp))
        Column(Modifier.weight(1f).fillMaxHeight()) {
            // Ligne du haut : chaîne et heure (zone de largeur fixe), barre de progression toujours au même endroit,
            // genre calé au bord droit.
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(niceName(sch.name), color = Th.text.copy(alpha = 0.8f), fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.widthIn(max = 260.dp))
                if (pr != null) {
                    Text("  ·  ", color = Th.text.copy(alpha = 0.8f), fontSize = 13.sp)
                    // En cours : début, barre, temps restant (comme la liste horizontale). Sinon : début - fin.
                    if (pr.start <= nowMs && nowMs < pr.stop) {
                        Text(dayHm(pr.start), color = G_GOLD, fontSize = 13.sp, fontWeight = FontWeight.Bold, maxLines = 1, softWrap = false)
                        Bar(fracOf(pr, nowMs), Modifier.padding(horizontal = 10.dp).width(130.dp), 6.dp)
                        Text("+" + barDur(pr.stop - nowMs), color = Th.text.copy(alpha = 0.8f), fontSize = 13.sp, maxLines = 1, softWrap = false)
                    } else {
                        Text("${dayHm(pr.start)} - ${hm(pr.stop)}", color = G_GOLD, fontSize = 13.sp, fontWeight = FontWeight.Bold, maxLines = 1, softWrap = false)
                    }
                }
                Spacer(Modifier.weight(1f))
                if (pr != null && pr.cat.isNotBlank()) {
                    Text(pr.cat, color = Th.text.copy(alpha = 0.8f), fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(start = 12.dp).widthIn(max = 220.dp))
                }
            }
            Text(
                pr?.title ?: tr("No information"), color = Th.text, fontSize = 20.sp, fontWeight = FontWeight.Bold,
                maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 2.dp)
            )
            if (pr != null) {
                if (pr.sub.isNotBlank() && pr.sub != pr.desc) {
                    Text(pr.sub, color = Th.text.copy(alpha = 0.9f), fontSize = 13.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                // Description : 3 lignes visibles ; si elle est plus longue, elle défile très lentement vers le haut.
                SlowDesc(remember(pr.desc) { dropCredits(pr.desc) }, Modifier.padding(top = 4.dp).widthIn(max = 760.dp).fillMaxWidth().weight(1f))
            }
        }
    }
}

// « ≡ Info » : petite touche dessinée, dans le coin du panneau.
@Composable
private fun InfoHint(modifier: Modifier = Modifier) {
    val c = Th.text.copy(alpha = 0.75f)
    Row(
        modifier.softEdge(RoundedCornerShape(6.dp), Th.text.copy(alpha = 0.28f)).padding(horizontal = 7.dp, vertical = 1.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(Modifier.width(10.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            for (i in 0 until 3) Box(Modifier.fillMaxWidth().height(1.5.dp).background(c))
        }
        Text(tr("Info"), color = c, fontSize = 11.sp, lineHeight = 14.sp, fontWeight = FontWeight.Medium, maxLines = 1, softWrap = false, modifier = Modifier.padding(start = 6.dp))
    }
}

// Tous les détails d'un programme, au milieu du guide assombri (comme la touche i de Sky). La carte prend la hauteur du texte ;
// un texte très long défile avec Haut / Bas.
@Composable
fun InfoCard(ch: Channel, pr: Prog, nowMs: Long, st: androidx.compose.foundation.ScrollState) {
    val desc = remember(pr.desc) { dropCredits(pr.desc) }
    val credits = remember(pr.desc) { creditsOf(pr.desc) }
    val shape = RoundedCornerShape(18.dp)
    BoxWithConstraints(Modifier.fillMaxSize().background(Color(0xB3000000)), contentAlignment = Alignment.Center) {
        Column(
            Modifier.width(640.dp).heightIn(max = maxHeight - 72.dp).clip(shape).background(Th.guideBg.copy(alpha = 1f))
                .softEdge(shape, Th.text.copy(alpha = 0.16f)).padding(20.dp)
        ) {
            Row {
                Box(Modifier.size(192.dp, 108.dp).clip(RoundedCornerShape(10.dp))) {
                    if (pr.icon.isNotBlank()) ProgPic(pr.icon, Modifier.fillMaxSize()) { ArtBg(logo = ch.icon, cat = pr.cat, title = pr.title) }
                    else ArtBg(logo = ch.icon, cat = pr.cat, title = pr.title)
                }
                Column(Modifier.padding(start = 18.dp).weight(1f)) {
                    Text(pr.title, color = Th.text, fontSize = 20.sp, lineHeight = 24.sp, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    if (pr.sub.isNotBlank() && pr.sub != pr.desc)
                        Text(pr.sub, color = Th.text.copy(alpha = 0.9f), fontSize = 13.sp, lineHeight = 17.sp, fontWeight = FontWeight.Medium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Text(niceName(ch.name), color = Th.text.copy(alpha = 0.8f), fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 4.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("${dayHm(pr.start)} - ${hm(pr.stop)}", color = G_GOLD, fontSize = 13.sp, fontWeight = FontWeight.Bold, maxLines = 1, softWrap = false)
                        if (pr.start <= nowMs && nowMs < pr.stop) {
                            Bar(fracOf(pr, nowMs), Modifier.padding(horizontal = 10.dp).width(110.dp), 6.dp)
                            Text("+" + barDur(pr.stop - nowMs), color = Th.text.copy(alpha = 0.8f), fontSize = 13.sp, maxLines = 1, softWrap = false)
                        }
                    }
                    val min = (pr.stop - pr.start) / 60000L
                    val dur = if (min >= 60L) "${min / 60} h" + (if (min % 60L > 0L) " ${min % 60} min" else "") else "$min min"
                    Text(listOf(pr.cat, dur).filter { it.isNotBlank() }.joinToString(" \u00b7 "), color = Th.text.copy(alpha = 0.8f), fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            if (desc.isNotBlank() || credits.isNotEmpty()) Column(Modifier.padding(top = 14.dp).weight(1f, fill = false).verticalScroll(st, enabled = false)) {
                if (desc.isNotBlank()) Text(desc, color = Th.text.copy(alpha = 0.92f), fontSize = 14.sp, lineHeight = 20.sp)
                if (credits.isNotEmpty()) {
                    if (desc.isNotBlank()) Box(Modifier.padding(top = 12.dp, bottom = 8.dp).fillMaxWidth().height(1.dp).rule(Th.text.copy(alpha = 0.14f)))
                    for ((k, v) in credits) Text(
                        androidx.compose.ui.text.buildAnnotatedString {
                            pushStyle(androidx.compose.ui.text.SpanStyle(fontWeight = FontWeight.Bold)); append(k); pop()
                            append("  $v")
                        },
                        color = Th.text.copy(alpha = 0.85f), fontSize = 13.sp, lineHeight = 19.sp
                    )
                }
            }
            if (st.maxValue in 1 until Int.MAX_VALUE) Text(tr("Up / Down to read more"), color = Th.text.copy(alpha = 0.55f), fontSize = 11.sp, modifier = Modifier.padding(top = 8.dp))
        }
    }
}

// Description : autant de lignes entières que la place le permet (3 en général), jamais de ligne coupée.
// Si le texte est plus long, il défile très lentement (pause au début et à la fin) ; s'il tient, il ne bouge pas du tout.
@Composable
fun SlowDesc(text: String, modifier: Modifier) {
    val st = rememberScrollState()
    val dens = androidx.compose.ui.platform.LocalDensity.current.density
    val lineDp = 19
    LaunchedEffect(text) {
        st.scrollTo(0)
        delay(6000)
        while (true) {
            val max = st.maxValue
            // Moins d'une demi-ligne de plus : le texte tient, pas de défilement (plus de petit sursaut).
            if (max < lineDp * dens / 2f) break
            // ~2,5 dp par seconde : une ligne toutes les 7-8 secondes
            val dur = (max / dens * 1000f / 2.5f).toInt().coerceAtLeast(6000)
            try { st.animateScrollTo(max, androidx.compose.animation.core.tween(dur, easing = androidx.compose.animation.core.LinearEasing)) } catch (e: Exception) { if (e is kotlinx.coroutines.CancellationException) throw e }
            delay(6000)
            st.scrollTo(0)
            delay(6000)
        }
    }
    BoxWithConstraints(modifier) {
        // Petite tolérance : une ligne qui manque de quelques points tient quand même (plus d'espace vide sous la description).
        val n = ((maxHeight.value + 6f) / lineDp).toInt().coerceAtLeast(1)
        Box(Modifier.fillMaxWidth().wrapContentHeight(Alignment.Top, unbounded = true).requiredHeight((n * lineDp).dp).clipToBounds()) {
            Text(
                text, color = Th.text.copy(alpha = 0.88f), fontSize = 14.sp, lineHeight = lineDp.sp,
                modifier = Modifier.fillMaxWidth().verticalScroll(st, enabled = false)
            )
        }
    }
}

@Composable
fun EpgGrid(
    chans: List<Channel>, epg: Epg, current: Channel?, showNums: Boolean,
    recs: List<Rec>, remOn: Boolean, dvrSet: Boolean,
    onPlay: (Channel) -> Unit, onDvr: (Channel, Prog, String) -> Unit, onEdit: (Channel) -> Unit, onEditCat: (String) -> Unit, editing: Boolean = false, country: String = "", countryName: String = "", onCountry: () -> Unit = {},
    onCatchup: (Channel, Prog) -> Unit = { _, _ -> }, backDirect: Boolean = false, onVod: (LiveHit) -> Unit = {}, onBack: () -> Unit
) {
    // Bouton rond à côté du titre : guide vertical (VGuide.kt).
    if (Th.vguide) {
        VGuide(chans, epg, current, recs, remOn, onPlay, onDvr, onEdit, onEditCat, editing, country, countryName, onCountry, backDirect, onVod, onBack)
        return
    }
    var dvrFor by remember { mutableStateOf<Pair<Channel, Prog>?>(null) }
    var liveVodFor by remember { mutableStateOf<Triple<Channel, Prog, LiveHit>?>(null) }
    var toast by remember { mutableStateOf<Pair<String, String>?>(null) }
    LaunchedEffect(toast) { if (toast != null) { delay(2200); toast = null } }
    val scope = rememberCoroutineScope()
    // Colonne des chaînes : plus étroite quand on n'affiche que les logos.
    // Logos seuls : juste la place du logo et de l'icône replay (plus de grand vide avant les tuiles).
    val lw = if (Th.guideCh == 2) (if (showNums) 136.dp else 108.dp) else LW
    val density = LocalDensity.current
    var nowMs by remember { mutableStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(30000)
            nowMs = System.currentTimeMillis()
        }
    }
    val slot = 30 * 60000L
    // La grille avance avec l'heure : à chaque nouvelle demi-heure, elle repart de la demi-heure en cours (comme TiviMate / Sky).
    val nowSlot = (nowMs / slot) * slot
    // Le passé (replay) a son propre écran : la grille commence toujours à maintenant.
    val pastMin = 0
    val winStart = nowSlot - pastMin * 60000L
    // Longueur de la grille : le réglage « Days ahead », sans aller au-delà de la fin réelle du guide (36 h au moins).
    val guideMin = remember(epg, GuideDays.hours, nowSlot) {
        val end = epg.progs.values.maxOfOrNull { it.lastOrNull()?.stop ?: 0L } ?: 0L
        val real = ((end - nowSlot) / 60000L).toInt()
        real.coerceIn(TOTAL_MIN, (GuideDays.aheadMs / 60000L).toInt().coerceAtLeast(TOTAL_MIN))
    }
    val span = guideMin + pastMin
    val winEnd = winStart + span * 60000L
    // La catégorie n'est mémorisée que si on lance une chaîne depuis le guide ; sinon on revient sur la chaîne en cours.
    // Seulement au retour de Recherche / Réglages / Multiview (le menu va rouvrir sur leur icône) ;
    // ouvert depuis le menu ou le mini lecteur, le guide repart de la chaîne en cours.
    // Retour du VOD : pas d'icône du menu à rouvrir, la sélection revient directement sur la tuile quittée.
    val keptVod = remember { GuideState.keep && GuideState.fromVod }
    val kept = remember {
        // (Ou passage du guide vertical à la grille : même chaîne, même catégorie.)
        (GuideSwitch.on || (GuideState.keep && (GuideState.fromVod || (RailNav.back.isNotEmpty() && RailNav.back != "guide"))))
            .also { GuideState.keep = false; GuideState.fromVod = false }
    }
    var cat by remember {
        mutableStateOf(
            if (kept) GuideState.kCat
            else GuideState.cat.takeIf { c -> c.isEmpty() || chans.any { Favs.isIn(it, c) && it.id == current?.id } } ?: ""
        )
    }
    val played = remember { booleanArrayOf(false) }
    // Lancée depuis « ★ Favorites » : le zapping reste dans les favoris.
    val play: (Channel) -> Unit = { ch -> GuideState.cat = cat; played[0] = true; FavZap.on = cat == Favs.CAT; onPlay(ch) }
    val favIds = Favs.ids
    val cats = remember(chans, favIds) { Favs.cats(chans, chans.map { it.cat }.distinct()) }
    val lockTags = Lock.tags(country, cats)
    var want by remember { mutableStateOf("") }      // catégorie qu'on vient d'ouvrir avec le code
    if (cat.isNotEmpty() && cat !in cats) cat = ""
    val rows = remember(chans, cat, favIds) { if (cat.isEmpty()) chans else Favs.inCat(chans, cat) }
    val numOf = remember(chans) { chans.withIndex().associate { it.value.id to it.index + 1 } }
    val hs = rememberScrollState(if (kept) GuideState.kH else 0)
    // Nouvelle demi-heure : la grille repart de la demi-heure en cours ; si on était défilé vers la droite, la vue ne saute pas.
    val lastSlot = remember { longArrayOf(nowSlot) }
    LaunchedEffect(nowSlot) {
        val d = nowSlot - lastSlot[0]
        lastSlot[0] = nowSlot
        if (d > 0 && hs.value > 0) {
            val px = with(density) { (d / 60000f * DPM).dp.toPx() }.toInt()
            try { hs.scrollTo((hs.value - px).coerceAtLeast(0)) } catch (e: Exception) { if (e is kotlinx.coroutines.CancellationException) throw e }
        }
    }
    var vw by remember { mutableStateOf(0) }
    val startIdx = rows.indexOfFirst { it.id == current?.id }.coerceAtLeast(0)
    val ls = rememberLazyListState(
        initialFirstVisibleItemIndex = if (kept) GuideState.kIdx else (startIdx - 3).coerceAtLeast(0),
        initialFirstVisibleItemScrollOffset = if (kept) GuideState.kOff else 0
    )
    var sel by remember {
        val kc = if (kept) rows.firstOrNull { it.id == GuideState.kCh } else null
        mutableStateOf<Pair<Channel, Prog?>?>(
            if (kc != null) Pair(kc, epg.progs[kc.epgId]?.firstOrNull { it.start == GuideState.kProg } ?: epg.now(kc.epgId))
            else if (current != null) Pair(current, epg.now(current.epgId)) else null
        )
    }
    DisposableEffect(Unit) {
        onDispose {
            GuideState.keep = !played[0]
            GuideState.kCat = cat; GuideState.kCh = sel?.first?.id ?: Int.MIN_VALUE; GuideState.kProg = sel?.second?.start ?: 0L
            GuideState.kIdx = ls.firstVisibleItemIndex; GuideState.kOff = ls.firstVisibleItemScrollOffset; GuideState.kH = hs.value
        }
    }
    // Préchargement des vignettes (comme Netflix / Google TV) : l'image arrive avant la sélection.
    val pfCtx = androidx.compose.ui.platform.LocalContext.current
    fun pfProgs(ch: Channel, now: Long): List<Prog> =
        mergeShorts((epg.progs[ch.epgId] ?: emptyList()).filter { it.stop > now && it.start < now + 12 * 3600000L })
    // 1) Ouverture / catégorie / défilement : chaînes à l'écran puis 5 dessous et 5 dessus, programme actuel + 2 suivants.
    val pfTop by remember { derivedStateOf { ls.firstVisibleItemIndex / 3 } }
    LaunchedEffect(rows, pfTop) {
        delay(350)
        val now = System.currentTimeMillis()
        val first = ls.firstVisibleItemIndex
        val order = (first until first + 12) + ((first - 5) until first).reversed()
        val urls = ArrayList<String>()
        for (i in order) {
            val ch = rows.getOrNull(i) ?: continue
            pfProgs(ch, now).take(3).forEach { if (it.icon.isNotBlank()) urls.add(it.icon) }
        }
        PicPrefetch.run(pfCtx, urls)
    }
    // 2) Pendant le déplacement : voisins du programme choisi (gauche / droite) et même heure sur les chaînes au-dessus / en dessous.
    LaunchedEffect(sel) {
        val s = sel ?: return@LaunchedEffect
        delay(250)
        val now = System.currentTimeMillis()
        val ri = rows.indexOfFirst { it.id == s.first.id }
        if (ri < 0) return@LaunchedEffect
        val urls = ArrayList<String>()
        val own = pfProgs(s.first, now)
        val pi = own.indexOfFirst { it.start == s.second?.start }
        if (pi >= 0) for (d in listOf(1, -1, 2, 3)) own.getOrNull(pi + d)?.icon?.let { if (it.isNotBlank()) urls.add(it) }
        val t = maxOf(s.second?.start ?: now, now)
        for (d in listOf(1, -1, 2, -2, 3)) {
            val ch = rows.getOrNull(ri + d) ?: continue
            pfProgs(ch, now).firstOrNull { it.start <= t && t < it.stop }?.icon?.let { if (it.isNotBlank()) urls.add(it) }
        }
        PicPrefetch.run(pfCtx, urls)
    }
    // Garde toujours 7 chaînes entières : la liste s'aligne sur la chaîne sélectionnée.
    val rowsNow by rememberUpdatedState(rows)
    // Changement de catégorie : la liste repart toujours de la première chaîne
    var catFirst by remember { mutableStateOf(true) }
    // [0] = centre (px) of the selected tile, [1] = centre kept while moving Up/Down (-1 = none)
    val mids = remember { floatArrayOf(-1f, -1f, 0f) }
    // Heure de la dernière touche Droite / Gauche qui change de programme (0 = non) : la tuile choisie est alors montrée en entier.
    val horizAt = remember { longArrayOf(0L) }
    val hGlide = remember { HourGlide() }          // Gauche / Droite maintenues : la grille glisse d'un mouvement continu
    var hHold by remember { mutableStateOf(false) }
    val hEnd = remember { arrayOfNulls<kotlinx.coroutines.Job>(1) }
    LaunchedEffect(cat) {
        if (catFirst) { catFirst = false; return@LaunchedEffect }
        // Nouvelle catégorie : le panneau de détails ne s'ouvre que sur la chaîne en cours de lecture si elle en fait partie ;
        // sinon aucun panneau (il s'ouvrira quand on descendra dans la grille).
        val rs = rowsNow
        val ch = rs.firstOrNull { it.id == current?.id }
        mids[1] = -1f
        sel = if (ch != null) Pair(ch, epg.now(ch.epgId)) else null
        val idx = if (ch == null) 0 else rs.indexOf(ch)
        try { ls.scrollToItem((idx - 3).coerceAtLeast(0)) } catch (e: Exception) { if (e is kotlinx.coroutines.CancellationException) throw e }
    }
    // Choix de la tuile d'arrivée de chaque ligne affichée (Haut / Bas gérés par le guide lui-même).
    val rowPick = remember { HashMap<Int, (Float) -> FocusRequester>() }
    val chipState = androidx.compose.foundation.lazy.rememberLazyListState()
    val chipBar = remember { BarGlide() }   // glissement de la barre (le même que le football)
    // La barre des catégories a-t-elle le focus ? (sinon la catégorie choisie n'est qu'un contour)
    var chipsFocus by remember { mutableStateOf(false) }
    val chipReq = remember { FocusRequester() }
    // Catégories du guide : la grille change quand on s'arrête 0,3 s sur une pastille (sans OK).
    val chipJob = remember { arrayOfNulls<kotlinx.coroutines.Job>(1) }
    // Catégorie ouverte avec le code : elle a repris sa place dans la barre, la sélection la suit.
    LaunchedEffect(want, cats) {
        val w = want
        if (w.isEmpty() || w !in cats) return@LaunchedEffect
        cat = w
        delay(60)
        try { chipState.scrollToItem((cats.indexOf(w) + 1 + (if (countryName.isNotEmpty()) 1 else 0) - 2).coerceAtLeast(0)) } catch (e: Exception) { if (e is kotlinx.coroutines.CancellationException) throw e }
        for (k in 0 until 6) { try { chipReq.requestFocus(); break } catch (e: Exception) { }; delay(30) }
        want = ""
    }
    fun chipGo(c: String) {
        chipJob[0]?.cancel()
        if (cat != c) chipJob[0] = scope.launch { delay(300); cat = c }
    }
    var gridFocus by remember { mutableStateOf(false) }
    fun focusChips() {
        // Index de la pastille dans la barre (le pays, s'il est là, est la 1re pastille).
        val ci = (if (cat.isEmpty()) 0 else (cats.indexOf(cat) + 1).coerceAtLeast(0)) + (if (countryName.isNotEmpty()) 1 else 0)
        scope.launch {
            // La barre ne bouge pas si la pastille est déjà entièrement visible (comme Netflix / Google TV) ;
            // sinon elle vient à la même place que pendant le parcours (3e position).
            val li = chipState.layoutInfo
            val it0 = li.visibleItemsInfo.firstOrNull { it.index == ci }
            val full = it0 != null && it0.offset >= li.viewportStartOffset && it0.offset + it0.size <= li.viewportEndOffset
            if (!full) try { chipState.scrollToItem((ci - 2).coerceAtLeast(0)) } catch (e: Exception) { if (e is kotlinx.coroutines.CancellationException) throw e }
            delay(60)
            try { chipReq.requestFocus() } catch (e: Exception) { }
        }
    }
    // Sortie du menu (Droite) : retour sur la catégorie en cours si on venait des catégories
    // (sinon la sélection tombait sur une autre catégorie à la même hauteur, et la changeait).
    var lastChips by remember { mutableStateOf(false) }
    LaunchedEffect(chipsFocus, gridFocus) { if (chipsFocus) lastChips = true else if (gridFocus) lastChips = false }
    var wrapId by remember { mutableStateOf<Int?>(null) }
    // Programme à reprendre après l'éditeur / "Find better picture" (heure de début), sinon celui en cours.
    var wrapProg by remember { mutableStateOf<Long?>(null) }
    // Le programme choisi vient de se terminer (sa tuile disparaît) : la sélection passe au programme en cours de la même chaîne.
    LaunchedEffect(nowMs) {
        val s = sel ?: return@LaunchedEffect
        val p = s.second ?: return@LaunchedEffect
        if (p.stop > nowMs) return@LaunchedEffect
        sel = Pair(s.first, epg.now(s.first.epgId))
        if (gridFocus) { mids[1] = -1f; wrapProg = null; wrapId = s.first.id }
    }
    // Sortie du menu : la catégorie (si on venait des catégories), sinon le programme choisi (même chaîne, même programme).
    val retNow = androidx.compose.runtime.rememberUpdatedState({
        if (lastChips) { focusChips(); true }
        else {
            val s = sel
            if (s != null && rows.any { it.id == s.first.id }) { wrapProg = s.second?.start; wrapId = s.first.id; true } else false
        }
    })
    DisposableEffect(Unit) {
        val f = { retNow.value() }
        RailNav.returnFocus = f
        onDispose { if (RailNav.returnFocus === f) RailNav.returnFocus = null }
    }
    // Retour : d'abord vers les catégories (si on est dans la grille), puis ferme le guide
    // Programmes : Retour remonte aux catégories. Catégories : Retour ouvre le menu,
    // ou revient directement au mini lecteur si le guide a été ouvert depuis lui (comme Kodi / TiviMate).
    val holdLast = remember { arrayOfNulls<Int>(1) }
    val holdAt = remember { longArrayOf(0L) }
    BackHandler { if (gridFocus) focusChips() else if (backDirect) onBack() else RailNav.focusMenu?.invoke() ?: onBack() }   // en haut : Retour ouvre le menu
    // Un seul « temps » pour tout le mouvement Haut / Bas : le panneau se referme sous l'ancienne chaîne, s'ouvre sous la
    // nouvelle et la liste glisse d'une ligne, tous réglés sur la même animation, image par image (plus d'image de décalage).
    val selIdNow = sel?.first?.id
    val shownSelArr = remember { arrayOf<Int?>(selIdNow) }
    var panelFrom by remember { mutableStateOf<Int?>(null) }
    var fromScale by remember { mutableStateOf(1f) }
    var panelAnim by remember { mutableStateOf(androidx.compose.animation.core.Animatable(1f)) }
    // Touche Haut / Bas maintenue (comme Sparkle / TiviMate) : le panneau de détails se replie et les lignes défilent
    // légères ; il se rouvre sous la chaîne choisie 0,35 s après qu'on s'arrête (ou qu'on relâche).
    var holding by remember { mutableStateOf(false) }
    var followTo by remember { mutableStateOf(-1) }
    var holdTick by remember { mutableStateOf(0) }
    LaunchedEffect(holdTick) {
        if (holdTick == 0) return@LaunchedEffect
        delay(350)
        holding = false
        followTo = -1
        // Réouverture : même animation que d'habitude (le panneau grandit, la liste remonte s'il dépasse en bas).
        fromScale = 0f
        panelFrom = null
        panelAnim = androidx.compose.animation.core.Animatable(0f)
    }
    // Suivi continu pendant l'appui maintenu : à chaque image, la liste avance vers la ligne visée (4e ligne)
    // avec une vitesse régulière ; quand la sélection avance au même rythme, le mouvement est fluide, sans arrêt entre les lignes.
    // (La boucle ne tourne que pendant le suivi : aucune image calculée pour rien le reste du temps.)
    val following = followTo >= 0
    LaunchedEffect(following) {
        if (!following) return@LaunchedEffect
        var last = 0L
        while (followTo >= 0) {
            val t = androidx.compose.runtime.withFrameNanos { it }
            val dt = if (last == 0L) 0.016f else ((t - last) / 1e9f).coerceIn(0.001f, 0.05f)
            last = t
            val ft = followTo
            if (ft < 0) break
            val vi = ls.layoutInfo.visibleItemsInfo
            val rowPx = vi.firstOrNull()?.size?.toFloat() ?: continue
            if (rowPx <= 0f) continue
            val curPx = ls.firstVisibleItemIndex * rowPx + ls.firstVisibleItemScrollOffset
            val diff = ft * rowPx - curPx
            if (kotlin.math.abs(diff) < 0.5f || (diff > 0 && !ls.canScrollForward) || (diff < 0 && !ls.canScrollBackward)) {
                if (!holding) followTo = -1
                continue
            }
            // Loin (ex. boucle) : saut direct ; sinon rapprochement doux et régulier.
            if (kotlin.math.abs(diff) > rowPx * 4f) { try { ls.scrollToItem(ft) } catch (e: Exception) { if (e is kotlinx.coroutines.CancellationException) throw e }; continue }
            val k = 1f - kotlin.math.exp(-dt * 16f)
            var step = diff * k
            val minStep = rowPx * 6f * dt
            if (kotlin.math.abs(step) < minStep) step = kotlin.math.sign(diff) * minOf(minStep, kotlin.math.abs(diff))
            ls.dispatchRawDelta(step)
        }
    }
    val holdF by androidx.compose.animation.core.animateFloatAsState(
        if (holding) 0f else 1f, androidx.compose.animation.core.tween(if (holding) 120 else 0), label = "holdF"
    )
    if (selIdNow != shownSelArr[0]) {
        // Touche maintenue : le panneau qui s'ouvrait repart de la hauteur déjà atteinte.
        fromScale = panelAnim.value
        panelFrom = shownSelArr[0]
        shownSelArr[0] = selIdNow
        panelAnim = androidx.compose.animation.core.Animatable(0f)
    }
    LaunchedEffect(panelAnim) {
        val a = panelAnim
        val id = selIdNow
        val idx = if (id == null) -1 else rowsNow.indexOfFirst { it.id == id }
        val first = ls.firstVisibleItemIndex
        // La chaîne choisie reste sur la 4e ligne et c'est la liste qui défile ; en bas de liste, la liste s'arrête d'elle-même
        // à sa vraie fin (panneau compris) et la sélection descend. (Avant : arrêt calculé à « 7 lignes », trop tôt → panneau coupé.)
        val target = if (idx >= 0) (idx - 3).coerceAtLeast(0) else first
        // Touche maintenue : la liste suit la sélection d'un mouvement continu (voir plus bas), sans animation par ligne
        // (avant : chaque ligne démarrait et s'arrêtait -> à-coups et petits retours en arrière).
        if (holding && a.value < 1f && idx >= 0) {
            followTo = target
            a.snapTo(1f)
            return@LaunchedEffect
        }
        // Un vrai glissement, compté en images affichées. (Avant : l'image lente juste après l'appui, quand les détails sont préparés,
        // mangeait presque toute l'animation : tout changeait en 1 ou 2 images.)
        suspend fun paced(each: (Float) -> Unit) {
            val v0 = a.value
            var last = androidx.compose.runtime.withFrameNanos { it }
            var t = 0f
            while (t < PANEL_MS) {
                val n = androidx.compose.runtime.withFrameNanos { it }
                t += ((n - last) / 1_000_000f).coerceIn(0f, 17f)
                last = n
                val k = (t / PANEL_MS).coerceAtMost(1f)
                a.snapTo(v0 + (1f - v0) * (1f - (1f - k) * (1f - k)))
                each(a.value)
            }
        }
        // Le panneau grandit sous la chaîne choisie : s'il dépasse le bas de l'écran (bas de liste), la liste remonte
        // d'autant, image par image, en même temps qu'il s'ouvre (jamais de panneau coupé).
        fun keepIn() {
            if (idx < 0) return
            val li = ls.layoutInfo
            val vi = li.visibleItemsInfo.firstOrNull { it.index == idx } ?: return
            val ov = vi.offset + vi.size - li.viewportEndOffset
            if (ov > 0) ls.dispatchRawDelta(ov.toFloat())
        }
        try {
            if (a.value >= 1f) {
                // Ouverture du guide : placé directement.
                if (idx >= 0 && (target != first || ls.firstVisibleItemScrollOffset != 0)) ls.scrollToItem(target)
                repeat(3) { androidx.compose.runtime.withFrameNanos { }; keepIn() }
                return@LaunchedEffect
            }
            val rowPx = ls.layoutInfo.visibleItemsInfo.firstOrNull { it.index == first }?.size ?: 0
            if (idx >= 0 && target > first && !ls.canScrollForward) {
                // Bas de liste atteint : la liste ne bouge plus, seule la sélection descend (panneau animé normalement).
                paced { keepIn() }
            } else if (idx >= 0 && kotlin.math.abs(target - first) <= 3 && rowPx > 0) {     // jusqu'à 3 : appuis rapides pendant un glissement
                val d = ((target - first) * rowPx - ls.firstVisibleItemScrollOffset).toFloat()
                if (d != 0f) {
                    // Défilement appliqué directement à chaque image de l'animation (rien ne peut l'interrompre ni le
                    // remplacer par un saut, pas même le défilement automatique d'Android vers la tuile choisie).
                    var prev = 0f
                    paced { v -> val cur = v * d; ls.dispatchRawDelta(cur - prev); prev = cur; keepIn() }
                } else paced { keepIn() }
            } else {
                if (idx >= 0 && target != first) ls.scrollToItem(target)
                a.snapTo(1f)
            }
            // Dernier réglage, une fois le panneau à sa taille finale (mise en page de l'image suivante).
            repeat(3) { androidx.compose.runtime.withFrameNanos { }; keepIn() }
        } catch (ex: Exception) { if (ex is kotlinx.coroutines.CancellationException) throw ex }
    }
    val req = remember { FocusRequester() }
    // Après l'éditeur de chaîne : si la chaîne a été masquée, la sélection passe à sa voisine (suivante, sinon précédente).
    val prevRows = remember { arrayOf(rows) }
    if (rows.any { it.id == sel?.first?.id }) prevRows[0] = rows
    var wasEditing by remember { mutableStateOf(false) }
    LaunchedEffect(editing) {
        if (editing) {
            wasEditing = true
        } else if (wasEditing) {
            wasEditing = false
            val id = sel?.first?.id
            val now = rowsNow
            if (id != null && now.isNotEmpty()) {
                val tgt: Channel? = if (now.any { it.id == id }) now.first { it.id == id } else {
                    val old = prevRows[0]
                    val pi = old.indexOfFirst { it.id == id }
                    val ids = now.map { it.id }.toHashSet()
                    (if (pi >= 0) (old.drop(pi + 1).firstOrNull { it.id in ids } ?: old.take(pi).lastOrNull { it.id in ids }) else null)
                        ?.let { n -> now.firstOrNull { it.id == n.id } } ?: now.first()
                }
                if (tgt != null) {
                    val keepP = if (tgt.id == id) sel?.second else null
                    sel = Pair(tgt, keepP ?: epg.now(tgt.epgId))
                    wrapProg = keepP?.start
                    val ix = now.indexOfFirst { it.id == tgt.id }
                    try { ls.scrollToItem((ix - 3).coerceAtLeast(0)) } catch (ex: Exception) { if (ex is kotlinx.coroutines.CancellationException) throw ex }
                    delay(150)
                    wrapId = tgt.id
                }
            }
        }
    }
    // Ouverture : la grille se place sur "maintenant", le passé reste à gauche.
    LaunchedEffect(pastMin) {
        if (pastMin > 0) {
            var n = 0
            while (hs.maxValue <= 0 && n < 60) { delay(16); n++ }
            try { hs.scrollTo(with(density) { (pastMin * DPM).dp.toPx().toInt() }) } catch (e: Exception) { if (e is kotlinx.coroutines.CancellationException) throw e }
        }
    }
    // Ouverture : la sélection va sur le programme en cours. Plusieurs essais : depuis le mini lecteur, le focus
    // tombait d'abord dans le menu de gauche (qui s'ouvrait) avant que la grille soit prête.
    // Garde : pendant 2 s, tant que l'utilisateur n'a touché à rien, si la sélection quitte la grille
    // (elle partait dans le menu de gauche juste après l'ouverture depuis le mini lecteur), on la remet.
    val userKey = remember { booleanArrayOf(false) }
    val switchReq = remember { FocusRequester() }
    LaunchedEffect(Unit) {
        // Retour d'un autre écran : le menu s'ouvre sur l'icône quittée ; la grille garde sa sélection pour la sortie du menu.
        if (keptVod) {
            // Même mécanisme que la boucle : la ligne quittée reprend la sélection, sur le programme quitté (plusieurs essais).
            delay(150)
            wrapProg = GuideState.kProg.takeIf { it > 0L }
            wrapId = GuideState.kCh.takeIf { it != Int.MIN_VALUE }
            return@LaunchedEffect
        }
        if (GuideSwitch.on) {
            // Passage d'une présentation à l'autre : la sélection reste sur le bouton rond.
            GuideSwitch.on = false
            for (k in 0 until 12) { delay(60); if (userKey[0]) break; try { switchReq.requestFocus() } catch (ex: Exception) { } }
            return@LaunchedEffect
        }
        if (kept) return@LaunchedEffect
        delay(200)
        for (k in 0 until 25) {
            if (userKey[0]) break
            if (!gridFocus) try { req.requestFocus() } catch (ex: Exception) { }
            delay(80)
        }
    }
    val nowX = ((nowMs - winStart) / 60000f * DPM).dp
    val gridFadeB by androidx.compose.animation.core.animateFloatAsState(if (ls.canScrollForward) 1f else 0f, label = "gridFadeB")
    // Programme choisi disponible dans le VOD ? (recherche complète, après un court arrêt sur la tuile)
    val vodCtx = androidx.compose.ui.platform.LocalContext.current
    var selHit by remember { mutableStateOf<LiveHit?>(null) }
    var selHitFor by remember { mutableStateOf<String?>(null) }
    // Repéré par titre + heure : deux programmes du même nom peuvent être différents (film / épisode).
    fun vk(p: Prog?): String? = p?.let { it.title + "@" + it.start }
    fun around(c: Channel?): List<Prog>? = c?.let { epg.progs[it.epgId] }
    val selKey = vk(sel?.second)
    LaunchedEffect(selKey, LiveVod.ready) {
        selHit = null; selHitFor = null
        val sp = sel?.second
        val sa = around(sel?.first)
        if (sp == null || sp.title.isBlank()) return@LaunchedEffect
        LiveVod.quick(sp, sa)?.let { selHit = it; selHitFor = selKey }
        delay(300)
        val h = try { LiveVod.find(vodCtx, sp, sa) } catch (e: Exception) { if (e is kotlinx.coroutines.CancellationException) throw e; null }
        selHit = h; selHitFor = if (h != null) selKey else null
    }

    // Carte d'information (≡ ou Info) : la sélection reste sur la tuile, dessous.
    var infoFor by remember { mutableStateOf<Pair<Channel, Prog>?>(null) }
    val infoSt = rememberScrollState()
    LaunchedEffect(infoFor) { if (infoFor != null) infoSt.scrollTo(0) }
    BackHandler(enabled = infoFor != null) { infoFor = null }

    // Fond translucide comme avant : le direct reste visible derrière le guide
    // Fond : la vidéo en cours reste visible, avec un voile sombre qui s'épaissit vers le bas et vers la gauche
    // (comme le guide compact) au lieu d'un fond gris uniforme.
    Box(
        Modifier.fillMaxSize()
            .onPreviewKeyEvent {
                if (it.type == KeyEventType.KeyDown) userKey[0] = true
                val down = it.type == KeyEventType.KeyDown && it.nativeKeyEvent.repeatCount == 0
                val info = it.key == Key.Menu || it.key == Key.Info
                if (infoFor == null) {
                    // ≡ (Menu) ou Info sur un programme : carte avec tous les détails.
                    val s = sel
                    val p = s?.second
                    if (info && down && gridFocus && s != null && p != null) infoFor = s.first to p
                    info
                } else {
                    // Carte ouverte : le guide ne bouge pas. Retour passe au BackHandler ; OK ferme au relâchement (la tuile ne le voit pas).
                    when {
                        it.key == Key.Back -> false
                        info -> { if (down) infoFor = null; true }
                        it.key == Key.DirectionUp || it.key == Key.DirectionDown -> {
                            if (it.type == KeyEventType.KeyDown) {
                                val step = with(density) { 76.dp.roundToPx() } * (if (it.key == Key.DirectionDown) 1 else -1)
                                scope.launch { infoSt.animateScrollTo((infoSt.value + step).coerceIn(0, infoSt.maxValue)) }
                            }
                            true
                        }
                        it.key == Key.DirectionCenter || it.key == Key.Enter || it.key == Key.NumPadEnter -> { if (it.type == KeyEventType.KeyUp) infoFor = null; true }
                        else -> true
                    }
                }
            }
            // Voile sombre uni sur toute la vidéo (sans dégradé, donc sans séparation visible).
            .background(Th.night(0xE6))
    ) {
    // Menu vertical à gauche : le guide commence après lui ; en haut, le titre et les catégories.
    // Menu de gauche ouvert (plus large) : tout le guide glisse vers la droite, au même rythme que le menu (comme TiviMate).
    val railPush by androidx.compose.animation.core.animateDpAsState(if (RailNav.open.value) RAIL_OPEN - RAIL_W else 0.dp, label = "guidePush")
    Column(Modifier.fillMaxSize().padding(start = RAIL_W).graphicsLayer { translationX = railPush.toPx() }) {
        Row(
            Modifier.fillMaxWidth().padding(start = 24.dp, end = 24.dp, top = 12.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            PillTitle("Guide", nowMs)
            Spacer(Modifier.width(16.dp))
            // Bouton rond : guide vertical (et retour), en un clic.
            var swF by remember { mutableStateOf(false) }
            GuideSwitchIcon(
                swF,
                Modifier.focusRequester(switchReq).onFocusChanged { swF = it.isFocused }
                    .onPreviewKeyEvent { ev ->
                        if (ev.type != KeyEventType.KeyDown) false
                        else if (ev.key == Key.DirectionRight) { focusChips(); true }
                        else if (ev.key == Key.DirectionUp) true
                        else if (ev.key == Key.DirectionLeft) { if (ev.nativeKeyEvent.repeatCount == 0) RailNav.focusMenu?.invoke(); true }
                        else if (ev.key == Key.DirectionDown && rows.isNotEmpty()) {
                            // Vers la ligne choisie de la grille (comme depuis les catégories).
                            val tid = sel?.first?.id?.takeIf { id -> rows.any { it.id == id } } ?: rows.first().id
                            wrapProg = sel?.second?.start
                            val ix = rows.indexOfFirst { it.id == tid }
                            scope.launch {
                                try { if (ls.layoutInfo.visibleItemsInfo.none { it.index == ix }) ls.scrollToItem(ix.coerceAtLeast(0)) } catch (e: Exception) { if (e is kotlinx.coroutines.CancellationException) throw e }
                                wrapId = tid
                            }
                            true
                        } else false
                    }
                    .clickable(remember { androidx.compose.foundation.interaction.MutableInteractionSource() }, null) { GuideSwitch.go(vodCtx, cat, sel?.first?.id ?: Int.MIN_VALUE) }
            )
            Spacer(Modifier.width(10.dp))
            PillBar(Modifier.weight(1f), fadeStart = chipState.canScrollBackward, fadeEnd = chipState.canScrollForward) {
            LazyRow(
                // Bas depuis les catégories : toujours vers la grille (jamais vers le menu de gauche).
                modifier = Modifier.fillMaxWidth().onPlaced { chipBar.co[0] = it }.onFocusChanged { chipsFocus = it.hasFocus }.onPreviewKeyEvent { ev ->
                    if (ev.type == KeyEventType.KeyDown && ev.key == Key.DirectionDown && rows.isNotEmpty()) {
                        val tid = sel?.first?.id?.takeIf { id -> rows.any { it.id == id } } ?: rows.first().id
                        wrapProg = sel?.second?.start
                        val ix = rows.indexOfFirst { it.id == tid }
                        scope.launch {
                            try { if (ls.layoutInfo.visibleItemsInfo.none { it.index == ix }) ls.scrollToItem(ix.coerceAtLeast(0)) } catch (e: Exception) { if (e is kotlinx.coroutines.CancellationException) throw e }
                            wrapId = tid
                        }
                        true
                    } else false
                },
                state = chipState,
                horizontalArrangement = Arrangement.spacedBy(0.dp),
                contentPadding = PaddingValues(start = 4.dp, end = 30.dp)
            ) {
                // Pays (s'il y en a plusieurs) : globe + séparateur, comme dans la liste horizontale.
                if (countryName.isNotEmpty()) item { GCountry(countryName, onCountry) }
                // La catégorie qui a le focus reste en 3e position : jamais collée au bord (ni dans le fondu).
                // Catégorie ouverte en s'y posant (0,3 s, comme Google TV) ; le pays reste sur OK (il ouvre un choix).
                item { GChip(tr("All"), cat.isEmpty(), null, if (cat.isEmpty()) chipReq else null, { chipGo(""); chipBar.go(scope, chipState, 0) }, chipsFocus, onBlur = { chipJob[0]?.cancel() }, bar = chipBar) { cat = "" } }
                // Catégories verrouillées (cadenas) à la fin : OK demande le code. Même clé verrouillée ou ouverte : la sélection reste dessus.
                itemsIndexed(cats + lockTags, key = { _, c -> "c_" + c.removePrefix(Lock.TAG.toString()) }) { ci, c2 -> GChip(if (isLocked(c2)) c2.drop(1) else catName(c2), cat == c2, { if (c2 != Favs.CAT && !isLocked(c2)) onEditCat(c2) }, if (cat == c2) chipReq else null, { if (isLocked(c2)) chipJob[0]?.cancel() else chipGo(c2); chipBar.go(scope, chipState, (ci + 1 + (if (countryName.isNotEmpty()) 1 else 0) - 2).coerceAtLeast(0)) }, chipsFocus, onBlur = { chipJob[0]?.cancel() }, bar = chipBar, locked = isLocked(c2)) { if (isLocked(c2)) Lock.gate(true) { want = c2.drop(1) } else cat = c2 } }
            }
            }
        }
        Row(Modifier.fillMaxWidth().height(26.dp)) {
            Spacer(Modifier.width(lw))
            Box(Modifier.weight(1f).fillMaxHeight().onSizeChanged { vw = it.width }.horizontalScroll(hs, enabled = false)) {
                Box(Modifier.padding(start = 3.dp).width((span * DPM).dp).fillMaxHeight()) {
                    Text(
                        tr("ON NOW"), color = ACCENT, fontSize = 12.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.sp,
                        modifier = Modifier.align(Alignment.CenterStart).offset(x = nowX + 4.dp)
                    )
                    val first = ((winStart + slot - 1) / slot) * slot
                    val ymd = SimpleDateFormat("yyyyMMdd", Locale.US)
                    val todayKey = ymd.format(Date(nowSlot))
                    var skipK = -1
                    for (k in 0 until span / 30) {
                        val t = first + k * slot
                        if (k == skipK) continue
                        if (t < winEnd && Math.abs(t - nowMs) >= 22 * 60000L) {
                            // Premier créneau d'un nouveau jour : on affiche aussi la date.
                            val newDay = k > 0 && ymd.format(Date(t)) != ymd.format(Date(t - slot))
                            if (newDay) skipK = k + 1
                            Text(
                                if (newDay) SimpleDateFormat("EEE d MMM, HH:mm", Lang.loc).format(Date(t)).uppercase()
                                else if (ymd.format(Date(t)) != todayKey && Date(t).minutes == 0)
                                    SimpleDateFormat("EEE d, HH:mm", Lang.loc).format(Date(t)).uppercase()
                                else SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date(t)),
                                color = M_GRAY, fontSize = 13.sp,
                                modifier = Modifier.align(Alignment.CenterStart)
                                    .offset(x = ((t - winStart) / 60000f * DPM).dp)
                            )
                        }
                    }
                }
            }
        }
        // Voile plus sombre derrière la grille (chaînes + tuiles) : la vidéo ne se voit presque plus entre les lignes.
        Row(Modifier.weight(1f).fillMaxWidth().background(Brush.verticalGradient(0f to Th.night(0x59), 0.12f to Th.night(0x8C), 1f to Th.night(0x8C)))) {
            // Bord droit de la grille : les tuiles s'effacent en fondu au lieu d'être coupées net.
            Column(
                Modifier.weight(1f).fillMaxHeight()
                    .graphicsLayer { compositingStrategy = androidx.compose.ui.graphics.CompositingStrategy.Offscreen }
                    .drawWithContent {
                        drawContent()
                        // Fondu à droite (programmes qui continuent) et en bas (chaînes suivantes) au lieu d'une coupure nette.
                        // En bas : seulement s'il reste des chaînes dessous (la dernière chaîne est entière, sans fondu).
                        val fw = (if (Th.deep) 16.dp else 40.dp).toPx()
                        drawRect(
                            Brush.horizontalGradient(listOf(Color.Black, Color.Transparent), startX = size.width - fw, endX = size.width),
                            blendMode = androidx.compose.ui.graphics.BlendMode.DstIn
                        )
                        val fb = (if (Th.deep) 16.dp else 40.dp).toPx() * gridFadeB
                        if (fb > 0.5f) drawRect(
                            Brush.verticalGradient(listOf(Color.Black, Color.Transparent), startY = size.height - fb, endY = size.height),
                            blendMode = androidx.compose.ui.graphics.BlendMode.DstIn
                        )
                    }
            ) {
                BoxWithConstraints(
                    Modifier.weight(1f).fillMaxWidth().onFocusChanged {
                        gridFocus = it.hasFocus
                        // Touche Haut / Bas maintenue : si la sélection se perd (tuile ou ligne retirée pendant le défilement),
                        // elle revient tout de suite sur la ligne quittée, au lieu de partir dans le menu de gauche.
                        if (!it.hasFocus && System.currentTimeMillis() - RailNav.vKeyAt < 700) {
                            val m1 = mids[1]
                            scope.launch {
                                // On laisse d'abord le déplacement normal se faire (2 images) : on ne reprend la main que s'il a échoué.
                                androidx.compose.runtime.withFrameNanos { }
                                androidx.compose.runtime.withFrameNanos { }
                                for (k in 0 until 6) {
                                    if (gridFocus || RailNav.vKeyAt == 0L) break
                                    // Vers la ligne visée (pas celle qu'on quitte) : plus de retour en arrière pendant l'appui maintenu.
                                    val lid = holdLast[0] ?: break
                                    val ri = rows.indexOfFirst { r -> r.id == lid }
                                    if (ri < 0) break
                                    try {
                                        if (ls.layoutInfo.visibleItemsInfo.none { v -> v.index == ri }) ls.scrollToItem((ri - 3).coerceAtLeast(0))
                                    } catch (e: Exception) { if (e is kotlinx.coroutines.CancellationException) throw e }
                                    try { rowPick[lid]?.invoke(m1)?.requestFocus() } catch (e: Exception) { }
                                    androidx.compose.runtime.withFrameNanos { }
                                }
                            }
                        }
                    }.onPreviewKeyEvent { ev ->
                        // Boucle : Bas sur la dernière chaîne -> première. (Haut sur la première mène aux catégories.)
                        val id = sel?.first?.id
                        // Haut / Bas : l'heure de l'appui (le menu de gauche refuse la sélection juste après) ; autre touche : remis à zéro.
                        if (ev.type == KeyEventType.KeyDown) {
                            RailNav.vKeyAt = if (ev.key == Key.DirectionDown || ev.key == Key.DirectionUp) System.currentTimeMillis() else 0L
                            if (id != null && ev.key != Key.DirectionDown && ev.key != Key.DirectionUp) holdLast[0] = id
                        }
                        // Lecture ▶ (ou Lecture/Pause) sur un programme disponible dans le VOD : ouvre sa page (Retour revient au guide).
                        if ((ev.key == Key.MediaPlay || ev.key == Key.MediaPlayPause) && selHit != null && selHitFor == vk(sel?.second)) {
                            if (ev.type == KeyEventType.KeyUp) { GuideState.cat = cat; LiveVod.epHint = LiveVod.hintOf(sel?.second); selHit?.let { onVod(it) } }
                            return@onPreviewKeyEvent true
                        }
                        // ⏩ / ⏪ : même heure demain / hier (comme le +24 h de Sky), sur la même chaîne.
                        if ((ev.key == Key.MediaFastForward || ev.key == Key.MediaRewind) && id != null) {
                            if (ev.type == KeyEventType.KeyDown && ev.nativeKeyEvent.repeatCount == 0) {
                                val dayPx = with(density) { (1440 * DPM).dp.toPx() }
                                val maxPx = with(density) { (span * DPM).dp.toPx() } - 1f
                                val cur = if (mids[0] >= 0f) mids[0] else hs.value.toFloat()
                                val target = (cur + if (ev.key == Key.MediaFastForward) dayPx else -dayPx).coerceIn(0f, maxPx)
                                scope.launch {
                                    hs.scrollTo((target - vw / 5f).toInt().coerceAtLeast(0))
                                    delay(80)
                                    val pk = rowPick[id]
                                    if (pk != null) try { pk(if (target < dayPx / 2f && ev.key == Key.MediaRewind) -1f else target).requestFocus() } catch (e: Exception) { }
                                }
                            }
                            return@onPreviewKeyEvent true
                        }
                        if (ev.type == KeyEventType.KeyDown && (ev.key == Key.DirectionDown || ev.key == Key.DirectionUp) && mids[0] >= 0f) {
                            // Sur le programme en cours : Haut/Bas restent sur "maintenant" ; ailleurs : tuile voisine
                            mids[1] = if (mids[2] > 0f) -1f else mids[0].coerceIn(hs.value.toFloat(), (hs.value + vw).toFloat())
                        }
                        // Touche maintenue : une ligne à la fois, la suivante seulement quand la précédente est arrivée
                        // (au plus ~11 lignes / s). Avant, sur « All », les appuis s'empilaient pendant que les lignes se dessinaient :
                        // le guide se figeait, puis rattrapait d'un coup, et la sélection pouvait se perdre.
                        // Boucle en cours : on attend que la première chaîne ait la sélection.
                        if (wrapId != null && (ev.key == Key.DirectionUp || ev.key == Key.DirectionDown)) return@onPreviewKeyEvent true
                        if (ev.type == KeyEventType.KeyDown && (ev.key == Key.DirectionUp || ev.key == Key.DirectionDown) && ev.nativeKeyEvent.repeatCount > 0) {
                            // Appui maintenu : panneau replié jusqu'à l'arrêt.
                            holding = true
                            holdTick++
                            val nowK = System.currentTimeMillis()
                            // Ligne visée ancienne (ex. avant un changement de catégorie) : ne bloque plus l'appui maintenu.
                            val arrived = id != null && (holdLast[0] == null || holdLast[0] == id || nowK - holdAt[0] > 250L)
                            if (!arrived || nowK - holdAt[0] < 90L) return@onPreviewKeyEvent true
                            // En haut de la liste : l'appui maintenu s'arrête là (un nouvel appui va aux catégories).
                            // En bas : la boucle vers la première chaîne se fait aussi en maintenant la touche.
                            if (rows.isNotEmpty() && ev.key == Key.DirectionUp && id == rows.first().id) return@onPreviewKeyEvent true
                        }
                        if (ev.type == KeyEventType.KeyDown && ev.key == Key.DirectionUp && id != null && rows.isNotEmpty() && id == rows.first().id) {
                            RailNav.vKeyAt = 0L   // sortie voulue vers les catégories
                            focusChips()
                            return@onPreviewKeyEvent true
                        }
                        // Haut / Bas : toujours la chaîne juste au-dessus / en dessous, sur le programme du même moment
                        // (comme Google TV / Sky). Avant, la recherche automatique d'Android se perdait dans les très
                        // petits programmes qui se chevauchent (ex. France 4) et partait sur une tuile plus loin dans la ligne.
                        // Ligne pas encore affichée : la recherche normale prend le relais (elle fait défiler la liste).
                        if (ev.type == KeyEventType.KeyDown && (ev.key == Key.DirectionUp || ev.key == Key.DirectionDown) && id != null) {
                            val ri = rows.indexOfFirst { it.id == id }
                            val ti = if (ev.key == Key.DirectionUp) ri - 1 else ri + 1
                            val tr = rows.getOrNull(ti)
                            if (ri >= 0 && tr != null) {
                                holdLast[0] = tr.id   // ligne visée : c'est là que la sélection revient si elle se perd
                                holdAt[0] = System.currentTimeMillis()
                                val pk = rowPick[tr.id]
                                if (pk != null) {
                                    val ok = try { pk(mids[1]).requestFocus(); true } catch (e: Exception) { false }
                                    if (ok) return@onPreviewKeyEvent true
                                }
                                // Touche maintenue : la ligne suivante n'est pas encore prête. On ne laisse plus la recherche
                                // d'Android partir ailleurs (elle sortait parfois du guide et ouvrait le menu de gauche) :
                                // la liste avance jusqu'à cette ligne, puis la sélection s'y pose.
                                val m1 = mids[1]
                                scope.launch {
                                    try {
                                        if (ls.layoutInfo.visibleItemsInfo.none { it.index == ti }) ls.scrollToItem((ti - 3).coerceAtLeast(0))
                                        androidx.compose.runtime.withFrameNanos { }
                                        rowPick[tr.id]?.let { f -> f(m1).requestFocus() }
                                    } catch (e: Exception) { if (e is kotlinx.coroutines.CancellationException) throw e }
                                }
                                return@onPreviewKeyEvent true
                            }
                        }
                        if (ev.type == KeyEventType.KeyDown && rows.size > 1 && id != null &&
                            ev.key == Key.DirectionDown && id == rows.last().id
                        ) {
                            // Boucle vers la première chaîne. Le menu de gauche reste fermé pendant le saut (vKeyAt gardé),
                            // et la ligne quittée n'est pas reprise : c'est la première chaîne qui reçoit la sélection.
                            holdLast[0] = rows.first().id
                            wrapProg = null
                            // Le suivi continu de l'appui maintenu visait encore le bas de la liste : il ramenait la liste en bas
                            // et annulait la boucle. On l'arrête ici ; il reprend vers le haut avec l'appui suivant.
                            followTo = -1
                            scope.launch {
                                try { ls.scrollToItem(0) } catch (e: Exception) { if (e is kotlinx.coroutines.CancellationException) throw e }
                                wrapId = rows.first().id
                            }
                            true
                        } else {
                            false
                        }
                    }
                ) {
                    // 7 chaînes par écran + le panneau de détails qui s'ouvre sous la chaîne choisie (comme TiviMate).
                    val rowH = (maxHeight - PANEL_H) / 7
                    // Défilement vertical piloté seulement par le guide (pas de saut automatique d'Android vers la tuile choisie).
                    LazyColumn(state = ls, modifier = Modifier.fillMaxSize(), userScrollEnabled = false) {
                        items(rows, key = { it.id }) { ch ->
                            val isCur = ch.id == current?.id
                            val rawProgs = epg.progs[ch.epgId]
                            // Les programmes déjà terminés ne sont pas affichés (le passé a son écran : Replay).
                            // Avant, ceux finis depuis la demi-heure (ex. 20:00 → 20:10) restaient en petites tuiles avant "maintenant".
                            val progs = remember(rawProgs, winStart, nowMs) { mergeShorts((rawProgs ?: emptyList()).filter { it.stop > nowMs && it.start < winEnd }) }
                            val rowReq = remember { FocusRequester() }
                            val rr = if (isCur) req else rowReq
                            val tgt = progs.indexOfFirst { it.start <= nowMs && nowMs < it.stop }.coerceAtLeast(0)
                            val preqs = remember(progs.size) { List(progs.size) { FocusRequester() } }
                            LaunchedEffect(wrapId) {
                                if (wrapId == ch.id) {
                                    // Retour sur le programme choisi avant (s'il est encore affiché), sinon sur l'actuel.
                                    // Plusieurs essais rapprochés : la ligne doit d'abord être posée après le défilement.
                                    val wp = wrapProg
                                    val pi = if (wp != null) progs.indexOfFirst { it.start == wp } else -1
                                    for (k in 0 until 10) {
                                        delay(if (k == 0) 60 else 40)
                                        val ok = try { (if (pi >= 0 && pi != tgt) preqs[pi] else rr).requestFocus(); true } catch (ex: Exception) {
                                            try { rr.requestFocus(); true } catch (e2: Exception) { false }
                                        }
                                        if (ok) { delay(30); if (sel?.first?.id == ch.id) break }
                                    }
                                    wrapId = null
                                    wrapProg = null
                                }
                            }
                            // Seules les tuiles proches de la zone visible sont créées (une ligne = 36 h de programmes) :
                            // l'ouverture d'une catégorie et le défilement rapide deviennent beaucoup plus légers.
                            val vwE = if (vw > 0) vw else 1800
                            val half = (vwE / 2).coerceAtLeast(1)
                            val chunk by remember(half) { derivedStateOf { hs.value / half } }
                            // Zone préparée : l'écran visible + une demi-largeur d'écran de chaque côté (avant : un écran à gauche et
                            // près de trois à droite). Beaucoup moins de tuiles à créer pour chaque chaîne qui entre à l'écran en
                            // défilant (chaînes à nombreux programmes courts : La 1, Antena 3…) ; Droite / Gauche créent la suivante à temps.
                            val loPx = (chunk - 1) * half
                            val hiPx = (chunk + 3) * half
                            Row(Modifier.fillMaxWidth().height(rowH)) {
                                // Chaîne : numéro, logo et nom (voile doré sur la chaîne sélectionnée, lu au dessin).
                                Row(
                                    // Marge à gauche : la case de la chaîne choisie ne touche plus le bord du menu.
                                    // Chaque chaîne dans sa case, comme les tuiles des programmes (même hauteur, coins, liseré « verre ») ;
                                    // la chaîne choisie est plus claire, teintée de la couleur du thème (lu au dessin).
                                    Modifier.width(lw).fillMaxHeight().padding(start = 10.dp, top = 4.dp, bottom = 4.dp).clip(RoundedCornerShape(9.dp, ch.id and 0xFFF))
                                        .background(Th.cell.copy(alpha = 0.96f))
                                        .glassEdge(RoundedCornerShape(9.dp, ch.id and 0xFFF), 0f)
                                        .drawBehind {
                                            if (sel?.first?.id == ch.id && Th.tinted) {
                                                val sw = 2.5.dp.toPx()
                                                drawRoundRect(Th.sel, androidx.compose.ui.geometry.Offset(sw / 2f, sw / 2f), androidx.compose.ui.geometry.Size(size.width - sw, size.height - sw),
                                                    cornerR(9.dp.toPx() - sw / 2f), style = androidx.compose.ui.graphics.drawscope.Stroke(sw))
                                            } else if (sel?.first?.id == ch.id) {
                                                drawRect(Th.lift(0x33))
                                                drawRect(Th.wash(Th.sel, if (Th.atelier) 0.08f else 0.16f))
                                            }
                                        }
                                        .padding(start = 6.dp, end = 6.dp),
                                    // Logos seuls : logo (et icône replay) centrés dans la case.
                                    horizontalArrangement = if (Th.guideCh == 2 && !showNums) Arrangement.Center else Arrangement.Start,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    if (showNums) {
                                        Text("${numOf[ch.id] ?: ""}", color = M_GRAY, fontSize = 12.sp, maxLines = 1, softWrap = false, modifier = Modifier.width(28.dp))
                                    }
                                    // Réglage Display › Guide channels : 0 logo + nom, 1 nom seul, 2 logo seul (plus grand).
                                    val gm = Th.guideCh
                                    // Chaîne sans logo : on montre toujours son nom.
                                    val showLogo = gm != 1 && ch.icon.isNotBlank()
                                    val showName = gm != 2 || ch.icon.isBlank()
                                    if (showLogo) {
                                        // Logos seuls centrés : même place vide à gauche que l'icône replay à droite, le logo reste au centre de sa case.
                                        if (gm == 2 && !showNums && ch.arch > 0) Spacer(Modifier.width(16.dp))
                                        // Même boîte pour tous les logos (presque carrée) : ils ont tous la même taille.
                                        Box(
                                            Modifier.size(if (gm == 2) 58.dp else 54.dp, if (gm == 2) 44.dp else 38.dp),
                                            contentAlignment = Alignment.Center
                                        ) {
                                            // Même taille à l'œil pour tous, quelle que soit la source du logo (bord transparent retiré).
                                            EvenLogo(ch.icon, ch.invert, if (gm == 2) 58.dp else 54.dp, if (gm == 2) 44.dp else 38.dp, ax = 0.5f, ay = 0.5f)
                                            // Favori : petite étoile dans le coin du logo.
                                            if (ch.id in Favs.ids) Text("\u2605", color = Th.sel, fontSize = 10.sp, lineHeight = 10.sp, modifier = Modifier.align(Alignment.TopStart).offset(x = (-4).dp, y = (-3).dp))
                                        }
                                        // Replay : petite icône à part, à côté du logo (pas dessus)
                                        if (gm == 2 && ch.arch > 0) ReplayIcon(Th.sel, 11.dp, Modifier.padding(start = 5.dp))
                                    }
                                    if (showName) {
                                        if (showLogo) Spacer(Modifier.width(8.dp))
                                        Text(
                                            niceName(ch.name), color = if (isCur) Th.sel else Th.chanName,
                                            fontSize = if (gm == 1) 17.sp else 15.sp, fontWeight = FontWeight.SemiBold,
                                            maxLines = 2, lineHeight = if (gm == 1) 20.sp else 18.sp, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f)
                                        )
                                        if (ch.arch > 0) ReplayIcon(Th.sel, 11.dp, Modifier.padding(start = 6.dp))
                                    }
                                }
                                // Tuile d'arrivée quand on entre dans cette ligne (Haut / Bas) : le programme en cours,
                                // ou celui qui couvre le même moment que la tuile quittée (le plus proche, jamais plus loin dans la ligne).
                                // Touche Haut / Bas maintenue : tuiles « légères » (simple dessin, sans sélection ni actions) pour tout
                                // ce qui ne peut pas recevoir la sélection ; restent complètes : le programme en cours (tgt) et la tuile
                                // sous la colonne de la sélection. La sélection arrive donc toujours sur une vraie tuile ;
                                // à l'arrêt, toutes les tuiles redeviennent complètes.
                                val c0 = mids[0]
                                val realSet: Set<Int>? = if (!holding) null else {
                                    val st = HashSet<Int>()
                                    st.add(tgt)
                                    if (c0 >= 0f) for ((qi, q) in progs.withIndex()) {
                                        val qs = if (qi == 0 && q.start <= nowMs) winStart else maxOf(q.start, winStart)
                                        val qe = minOf(q.stop, winEnd)
                                        val x0 = with(density) { ((qs - winStart) / 60000f * DPM).dp.toPx() }
                                        val x1 = with(density) { ((qe - winStart) / 60000f * DPM).dp.toPx() }.coerceAtLeast(x0 + 1f)
                                        if (c0 >= x0 - 1f && c0 <= x1 + 1f) st.add(qi)
                                    }
                                    st
                                }
                                val pick: (Float) -> FocusRequester = { c ->
                                    if (c < 0f || progs.isEmpty()) {
                                        rr
                                    } else {
                                        var best = tgt
                                        var bd = Float.MAX_VALUE
                                        for ((qi, q) in progs.withIndex()) {
                                            val qs = if (qi == 0 && q.start <= nowMs) winStart else maxOf(q.start, winStart)
                                            val qe = minOf(q.stop, winEnd)
                                            val x0 = with(density) { ((qs - winStart) / 60000f * DPM).dp.toPx() }
                                            val x1 = with(density) { ((qe - winStart) / 60000f * DPM).dp.toPx() }.coerceAtLeast(x0 + 1f)
                                            if (qi != tgt && (x1 < loPx || x0 > hiPx)) continue
                                            if (realSet != null && qi !in realSet) continue   // tuile légère : pas de sélection possible
                                            val d0 = if (c < x0) x0 - c else if (c > x1) c - x1 else 0f
                                            if (d0 < bd) { bd = d0; best = qi }
                                        }
                                        if (best == tgt) rr else preqs[best]
                                    }
                                }
                                SideEffect { rowPick[ch.id] = pick }
                                DisposableEffect(ch.id) { onDispose { rowPick.remove(ch.id) } }
                                Box(
                                    Modifier.weight(1f).fillMaxHeight()
                                        .focusProperties { enter = { pick(mids[1]) } }
                                        // Gauche sur le programme en cours (bord gauche) : toujours le menu.
                                        // Sans cela, sur les chaînes à programmes très courts (tuiles regroupées / qui se chevauchent),
                                        // la recherche de focus partait vers une tuile plus à droite.
                                        .onPreviewKeyEvent { ev ->
                                            // Droite : toujours le programme suivant de la ligne, même s'il est encore hors de l'écran
                                            // (ex. « M+ Baloncesto » de 07:00 à 19:00 : la tuile suivante n'était pas encore créée, la sélection restait bloquée).
                                            // Long programme qui dépasse l'écran (comme TiviMate) : Droite / Gauche font d'abord défiler la grille
                                            // d'une heure en gardant la sélection ; on passe au programme voisin quand son bord est visible.
                                            // Seulement s'il est plus long que l'écran : sinon une touche = un programme (la grille le montre en entier dès qu'il est choisi).
                                            // Touche maintenue : programme par programme, au rythme de la grille, dans les deux sens. (Avant, Gauche allait plus vite que la
                                            // grille : le programme voisin n'existait pas encore et la sélection sautait d'un coup au programme en cours.)
                                            if (ev.type == KeyEventType.KeyDown && (ev.key == Key.DirectionRight || ev.key == Key.DirectionLeft)) {
                                                val sp = sel
                                                val sg = sp?.second
                                                val c0i = if (sp != null && sp.first.id == ch.id && sg != null) progs.indexOfFirst { it.start == sg.start } else -1
                                                if (ev.nativeKeyEvent.repeatCount > 0 && c0i >= 0) {
                                                    hHold = true
                                                    hEnd[0]?.cancel()
                                                    hEnd[0] = scope.launch { delay(300); hHold = false; hGlide.pend = -1 }
                                                    if (hGlide.busy(with(density) { 110.dp.toPx() })) return@onPreviewKeyEvent true
                                                    fun px0(i: Int) = with(density) { ((if (i == 0 && progs[i].start <= nowMs) 0L else maxOf(progs[i].start, winStart) - winStart) / 60000f * DPM).dp.toPx() }.toInt()
                                                    fun px1(i: Int) = with(density) { ((minOf(progs[i].stop, winEnd) - winStart) / 60000f * DPM).dp.toPx() }.toInt()
                                                    val right = ev.key == Key.DirectionRight
                                                    val ci = if (hGlide.pendCh == ch.id && hGlide.pend in progs.indices) hGlide.pend else c0i
                                                    val spd = with(density) { 1.3.dp.toPx() }
                                                    val v = hs.value
                                                    // Programme plus large que l'écran : on le parcourt d'abord jusqu'au bout.
                                                    val long = px1(ci) - px0(ci) > vw - 44
                                                    if (long && right && px1(ci) > v + vw - 40) { hGlide.to(scope, hs, px1(ci) - (vw * 0.8f).toInt(), spd); return@onPreviewKeyEvent true }
                                                    if (long && !right && ci > tgt && px0(ci) < v) { hGlide.to(scope, hs, maxOf(px0(ci) - vw / 5, 0), spd); return@onPreviewKeyEvent true }
                                                    val ni = if (right) ci + 1 else ci - 1
                                                    // Début (programme en cours) : la grille revient tout à gauche et on s'arrête ; un nouvel appui ouvre le menu.
                                                    if (!right && ni < tgt) { hGlide.to(scope, hs, 0, spd); return@onPreviewKeyEvent true }
                                                    if (ni !in progs.indices) return@onPreviewKeyEvent true
                                                    val fits = px1(ni) - px0(ni) <= vw - 44
                                                    hGlide.to(scope, hs, if (ni == tgt) 0 else maxOf(px0(ni) - vw / 5, if (fits) px1(ni) - vw + 44 else 0, 0), spd)
                                                    hGlide.pendCh = ch.id; hGlide.pend = ni
                                                    scope.launch {
                                                        for (k in 0 until 40) {
                                                            if (hGlide.pend != ni || hGlide.pendCh != ch.id) break
                                                            if (try { (if (ni == tgt) rr else preqs[ni]).requestFocus(); true } catch (e: Exception) { false }) break
                                                            androidx.compose.runtime.withFrameNanos { }
                                                        }
                                                    }
                                                    return@onPreviewKeyEvent true
                                                }
                                                hHold = false; hGlide.pend = -1; hGlide.stop()
                                            }
                                            if (ev.type == KeyEventType.KeyDown && (ev.key == Key.DirectionRight || ev.key == Key.DirectionLeft)) {
                                                val sp = sel
                                                if (sp != null && sp.first.id == ch.id && sp.second != null) {
                                                    val ci0 = progs.indexOfFirst { it === sp.second }
                                                    if (ci0 >= 0) {
                                                        val cp = progs[ci0]
                                                        val cs = if (ci0 == 0 && cp.start <= nowMs) winStart else maxOf(cp.start, winStart)
                                                        val cx0 = with(density) { ((cs - winStart) / 60000f * DPM).dp.toPx() }.toInt()
                                                        val cx1 = with(density) { ((minOf(cp.stop, winEnd) - winStart) / 60000f * DPM).dp.toPx() }.toInt()
                                                        val step = with(density) { (60 * DPM).dp.toPx() }.toInt()
                                                        val v = hs.value
                                                        val long = cx1 - cx0 > vw - 44
                                                        if (long && ev.key == Key.DirectionRight && cx1 > v + vw - 40) {
                                                            val t = minOf(v + step, cx1 - (vw * 0.8f).toInt()).coerceAtLeast(v + 1)
                                                            scope.launch { try { hGlide.slide(hs, t) } catch (e: Exception) { if (e is kotlinx.coroutines.CancellationException) throw e } }
                                                            return@onPreviewKeyEvent true
                                                        }
                                                        if ((long || ci0 <= tgt) && ev.key == Key.DirectionLeft && cx0 < v && v > 0) {
                                                            val t = maxOf(v - step, (cx0 - vw / 5).coerceAtLeast(0), 0)
                                                            scope.launch { try { hGlide.slide(hs, t) } catch (e: Exception) { if (e is kotlinx.coroutines.CancellationException) throw e } }
                                                            return@onPreviewKeyEvent true
                                                        }
                                                    }
                                                }
                                            }
                                            if (ev.type == KeyEventType.KeyDown)
                                                horizAt[0] = if (ev.key == Key.DirectionRight || ev.key == Key.DirectionLeft) android.os.SystemClock.uptimeMillis() else 0L
                                            if (ev.type == KeyEventType.KeyDown && ev.key == Key.DirectionRight) {
                                                val sp = sel
                                                if (sp == null || sp.first.id != ch.id) return@onPreviewKeyEvent false
                                                val ci = if (sp.second == null) -1 else progs.indexOfFirst { it === sp.second }
                                                val ni = ci + 1
                                                if (ci < 0 || ni >= progs.size) return@onPreviewKeyEvent false
                                                val np = progs[ni]
                                                val nxPx = with(density) { ((maxOf(np.start, winStart) - winStart) / 60000f * DPM).dp.toPx().toInt() }
                                                // Tuile suivante déjà créée (dans la zone préparée) : déplacement normal ; sinon on fait défiler d'abord.
                                                if (nxPx <= hiPx - 40) return@onPreviewKeyEvent false
                                                scope.launch {
                                                    try { hGlide.slide(hs, (nxPx - vw / 5).coerceAtLeast(0)) } catch (e: Exception) { if (e is kotlinx.coroutines.CancellationException) throw e }
                                                    delay(60)
                                                    horizAt[0] = android.os.SystemClock.uptimeMillis()
                                                    try { preqs[ni].requestFocus() } catch (e: Exception) { }
                                                }
                                                return@onPreviewKeyEvent true
                                            }
                                            if (ev.type != KeyEventType.KeyDown || ev.key != Key.DirectionLeft) false
                                            else {
                                                val sp = sel
                                                val atEdge = sp != null && sp.first.id == ch.id &&
                                                    (sp.second == null || progs.indexOfFirst { it === sp.second }.let { it in 0..tgt })
                                                val fm = RailNav.focusMenu
                                                if (atEdge && fm != null) { fm(); true } else false
                                            }
                                        }
                                        .focusGroup()
                                        // Défilement horizontal piloté seulement par le guide (plus de défilement automatique d'Android
                                        // quand une tuile reçoit la sélection : c'est lui qui laissait des tuiles coupées sous les chaînes).
                                        // Bord gauche de la zone des programmes à 6 dp de la case de la chaîne, coins arrondis comme les tuiles :
                                        // une tuile qui défile sous ce bord est coupée proprement, sans toucher la case des logos.
                                        .padding(start = 6.dp)
                                        .clip(GridLeftClip)
                                        .layout { m, c ->
                                            val pl = m.measure(c.copy(minWidth = 0, maxWidth = androidx.compose.ui.unit.Constraints.Infinity))
                                            // -6 dp : la 1re tuile (marges comprises) démarre pile sur ce bord, alignée sur les heures du haut.
                                            layout(c.maxWidth, pl.height) { pl.place(-hs.value - 6.dp.roundToPx(), 0) }
                                        }
                                ) {
                                    Box(Modifier.padding(start = 3.dp).width((span * DPM).dp).fillMaxHeight()) {
                                        // Ligne "maintenant" dessinée DERRIÈRE les tuiles : elle ne traverse plus les titres.
                                        if (nowX > 0.dp) {
                                            Box(Modifier.offset(x = nowX).width(2.dp).fillMaxHeight().background(G_GOLD))
                                        }
                                        if (progs.isEmpty()) {
                                            GBlock(
                                                null, ((nowSlot - winStart) / 60000f * DPM).dp, (guideMin * DPM).dp, nowMs, rr, if (ch.id in RecNow.ids) "REC" else "",
                                                { sel = Pair(ch, null); mids[0] = -1f; mids[1] = -1f; mids[2] = 0f }, { play(ch) }, { onEdit(ch) }
                                            )
                                        }
                                        // Trous du guide (aucun programme) : tuile « No information » (non sélectionnable), comme TiviMate.
                                        if (progs.isNotEmpty()) {
                                            val gaps = ArrayList<Pair<Long, Long>>()
                                            if (progs[0].start > nowMs) gaps.add(winStart to progs[0].start)
                                            for (gi in 0 until progs.size - 1) {
                                                val a = maxOf(progs[gi].stop, winStart)
                                                val b = progs[gi + 1].start
                                                if (b - a >= 60000L) gaps.add(a to b)
                                            }
                                            val lastStop = progs.last().stop
                                            if (lastStop < winEnd) gaps.add(maxOf(lastStop, winStart) to winEnd)
                                            for ((ga, gb) in gaps) {
                                                val gx = ((ga - winStart) / 60000f * DPM).dp
                                                val gw = ((minOf(gb, winEnd) - ga) / 60000f * DPM).dp
                                                val gxPx = with(density) { gx.toPx().toInt() }
                                                val gePx = with(density) { (gx + gw).toPx().toInt() }
                                                if (gePx < loPx || gxPx > hiPx || gw < 6.dp) continue
                                                GapTile(gx, gw) { hs.value }
                                            }
                                        }
                                        for ((pi, p) in progs.withIndex()) {
                                            // Le programme en cours part toujours du bord gauche de la grille (toutes les lignes alignées),
                                            // même s'il a commencé après le début de la demi-heure.
                                            val s = if (pi == 0 && p.start <= nowMs) winStart else maxOf(p.start, winStart)
                                            val e = minOf(p.stop, winEnd)
                                            val x = ((s - winStart) / 60000f * DPM).dp
                                            // Largeur mini 24 dp, mais jamais au point de recouvrir la tuile suivante (plus de tuiles empilées).
                                            val nx = progs.getOrNull(pi + 1)?.start
                                            val room = if (nx != null) ((maxOf(nx, s) - s) / 60000f * DPM).dp else 10000.dp
                                            val w = ((e - s) / 60000f * DPM).dp.coerceAtLeast(minOf(24.dp, room))
                                            val live = p.start <= nowMs && nowMs < p.stop
                                            val useReq = pi == tgt
                                            val xPx = with(density) { x.toPx().toInt() }
                                            val ePx = with(density) { (x + w).toPx().toInt() }
                                            if (!useReq && (ePx < loPx || xPx > hiPx)) continue
                                            val mk = recs.firstOrNull {
                                                // Par l'identifiant du programme : l'heure de début d'un enregistrement lancé en cours de route est la sienne.
                                                it.chId == ch.id && (it.state == "scheduled" || it.state == "recording") &&
                                                    it.id == "${ch.id}_${p.start}_${it.kind}"
                                            }?.let { if (it.kind != "rec") "⏰" else if (it.state == "recording") "REC" else "●" } ?: (if (Catchup.can(ch, p, nowMs)) "R" else "")
                                            androidx.compose.runtime.key(pi) {
                                            if (realSet != null && pi !in realSet) LightBlock(p, x, w, nowMs, mk) { hs.value }
                                            else GBlock(
                                                p, x, w, nowMs, if (useReq) rr else preqs[pi], mk,
                                                {
                                                    sel = Pair(ch, p)
                                                    mids[0] = (xPx + ePx) / 2f
                                                    mids[2] = if (live) 1f else 0f
                                                    mids[1] = -1f
                                                    val vs = hs.value
                                                    // Programme en cours : la grille revient toujours tout à gauche (plus de tuiles coupées sous les chaînes).
                                                    // Une seconde vérification corrige le défilement automatique d'Android qui pouvait s'arrêter avant.
                                                    // Droite / Gauche sur un programme qui tient à l'écran : on le montre en entier tout de suite
                                                    // (avant, il fallait une touche de plus, qui ne faisait que glisser la grille). Haut / Bas : rien ne change.
                                                    val byLR = horizAt[0] > 0L && android.os.SystemClock.uptimeMillis() - horizAt[0] < 300L
                                                    val whole = !useReq && ePx - xPx <= vw - 44 && horizAt[0] > 0L && android.os.SystemClock.uptimeMillis() - horizAt[0] < 300L
                                                    horizAt[0] = 0L
                                                    val tgtX = if (useReq) 0 else maxOf(xPx - vw / 5, if (whole) ePx - vw + 44 else 0, 0)
                                                    // Touche maintenue : la grille est déjà en route.
                                                    if (hHold) Unit
                                                    else if ((whole && ePx > vs + vw - 40) || useReq || xPx < vs || xPx > vs + (vw * 0.7f).toInt() || ePx < vs + 80) {
                                                        scope.launch {
                                                            // Droite / Gauche : vrai glissement (avant : 2 h parcourues en 2 ou 3 images). Haut / Bas : comme avant.
                                                            try { if (byLR) hGlide.slide(hs, tgtX) else hs.animateScrollTo(tgtX) } catch (e: Exception) { if (e is kotlinx.coroutines.CancellationException) throw e }
                                                            delay(40)
                                                            if (kotlin.math.abs(hs.value - tgtX) > 2) try { hs.scrollTo(tgtX) } catch (e: Exception) { if (e is kotlinx.coroutines.CancellationException) throw e }
                                                        }
                                                    }
                                                },
                                                {
                                                    // Programme en cours disponible dans le VOD : petit choix (chaîne / VOD) ; sinon la chaîne directement.
                                                    val lh = if (live) (if (selHitFor == vk(p)) selHit else null) ?: LiveVod.quick(p, around(ch)) else null
                                                    if (p.start > nowMs) {
                                                        dvrFor = Pair(ch, p)
                                                    } else if (lh != null) {
                                                        liveVodFor = Triple(ch, p, lh)
                                                    } else if (Catchup.can(ch, p, nowMs)) {
                                                        // Programme passé avec replay : lecture depuis l'archive du fournisseur.
                                                        GuideState.cat = cat
                                                        onCatchup(ch, p)
                                                    } else play(ch)
                                                },
                                                // Appui long : le menu proposera "Find better picture" pour CE programme.
                                                { PicFind.forMenu = p.title; onEdit(ch) },
                                                // Plus d'icône ▶ sur les tuiles (titres complets) : « IN YOUR VOD » reste dans le panneau de détails.
                                                false,
                                                { hs.value }
                                            )
                                            }
                                        }
                                    }
                                }
                            }
                            // Panneau de détails sous la chaîne choisie (style TiviMate / Sparkle) : titre, épisode, horaire,
                            // description et image du programme à droite, en fondu.
                            // Le panneau s'ouvre / se referme en glissant (même durée que la liste) ; en se refermant il garde son contenu.
                            // Zone à part (RowScopeOnly) : un changement de sélection ne redessine que ce panneau,
                            // plus toutes les lignes visibles et leurs tuiles (c'est ce qui faisait avancer la liste par à-coups).
                            RowScopeOnly {
                            val sp = sel
                            val open = sp != null && sp.first.id == ch.id
                            val closing = !open && panelFrom == ch.id
                            var shownP by remember { mutableStateOf<Prog?>(null) }
                            // Gauche / Droite maintenues : les détails attendent l'arrêt (sinon l'image et le texte de chaque programme défilaient).
                            if (open && (!hHold || shownP == null)) shownP = sp?.second
                            // Touche maintenue : panneau replié (ni image ni texte à préparer pour chaque ligne).
                            if ((open || closing) && holdF > 0.01f) Box(
                                Modifier.fillMaxWidth().clipToBounds().layout { m, c ->
                                    // Hauteur lue au moment de la mise en page (même image que le glissement de la liste).
                                    val v = panelAnim.value
                                    val f = (if (open) v else fromScale * (1f - v)) * holdF
                                    val h = (PANEL_H.toPx() * f).toInt().coerceAtLeast(0)
                                    val pl = m.measure(c.copy(minHeight = 0, maxHeight = PANEL_H.roundToPx()))
                                    layout(c.maxWidth, h) { pl.place(0, 0) }
                                }
                            ) {
                                Box(Modifier.fillMaxWidth().wrapContentHeight(Alignment.Top, unbounded = true)) {
                                    DetailInline(shownP, nowMs, lw, open && selHit != null && vk(shownP) == selHitFor, ch.icon)
                                }
                            }
                            }
                        }
                    }
                }
            }
        }
    }
    SideRail("guide")
    // Gardée pendant le fondu de fermeture.
    val infoLast = remember { arrayOfNulls<Pair<Channel, Prog>>(1) }
    infoFor?.let { infoLast[0] = it }
    androidx.compose.animation.AnimatedVisibility(
        visible = infoFor != null, modifier = Modifier.fillMaxSize(),
        enter = androidx.compose.animation.fadeIn(androidx.compose.animation.core.tween(150)),
        exit = androidx.compose.animation.fadeOut(androidx.compose.animation.core.tween(150))
    ) { infoLast[0]?.let { InfoCard(it.first, it.second, nowMs, infoSt) } }
    }
    val tt = toast
    if (tt != null) {
        androidx.compose.ui.window.Popup(
            alignment = Alignment.TopCenter,
            offset = androidx.compose.ui.unit.IntOffset(0, with(density) { 120.dp.roundToPx() })
        ) {
            Column(
                Modifier.clip(RoundedCornerShape(6.dp)).background(Th.dusk(Color(0xE6262626))).padding(horizontal = 28.dp, vertical = 16.dp)
            ) {
                Text(tt.first, color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.Medium)
                Text(tt.second, color = Color.White, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 4.dp))
            }
        }
    }
    val lv = liveVodFor
    if (lv != null) {
        // OK sur un programme en cours qui est aussi dans le VOD : « Watch channel » choisi d'avance (OK, OK = la chaîne).
        PanelDialog(own(lv.second.title), { liveVodFor = null }) {
            item { PItem("Watch channel", "Live on ${niceName(lv.first.name)}", { liveVodFor = null; play(lv.first) }, autoFocus = true) }
            item { PItem("Watch in your VOD", "From the start", { liveVodFor = null; GuideState.cat = cat; LiveVod.epHint = LiveVod.hintOf(lv.second); onVod(lv.third) }) }
        }
    }
    val d = dvrFor
    if (d != null) {
        // Déjà trouvé pendant le parcours (programme choisi) ; sinon recherche pendant l'ouverture du menu.
        val dHit by produceState<LiveHit?>(if (selHitFor == vk(d.second)) selHit else null, vk(d.second), LiveVod.ready) {
            value = try { LiveVod.find(vodCtx, d.second, around(d.first)) } catch (e: Exception) { if (e is kotlinx.coroutines.CancellationException) throw e; null }
        }
        DvrMenu(
            d.first, d.second, recs, remOn, nowMs, onDvr,
            onWatch = { dvrFor = null; play(d.first) }, onClose = { dvrFor = null },
            onDone = { msg -> toast = Pair(msg, d.second.title) },
            onVod = dHit?.let { h -> { LiveVod.epHint = LiveVod.hintOf(d.second); dvrFor = null; GuideState.cat = cat; onVod(h) } }
        )
    }
}

// Place un élément sous son parent (décalé de dy) sans prendre de place dans la mise en page.
private fun Modifier.below(dy: Dp, x: Dp = 0.dp): Modifier = this.layout { m, c ->
    val pl = m.measure(c.copy(minWidth = 0, minHeight = 0, maxHeight = androidx.compose.ui.unit.Constraints.Infinity))
    layout(pl.width, 0) { pl.place(x.roundToPx(), dy.roundToPx()) }
}


// Barre de progression commune au bandeau d'info et au mini lecteur (même place, même taille : rien ne bouge en passant de l'un à l'autre).
// Sous la barre : début, fin et, sur les chaînes avec replay, ● LIVE ou le retard.
@Composable
fun ProgTimeline(start: Long, stop: Long, nowMs: Long, canTs: Boolean, tsPos: Long, noTsMsg: Boolean = false, modifier: Modifier = Modifier) {
    val len = (stop - start).coerceAtLeast(1L).toFloat()
    val fLive = ((nowMs - start) / len).coerceIn(0f, 1f)
    val fPos = if (tsPos > 0L) ((tsPos - start) / len).coerceIn(0f, 1f) else fLive
    val behind = tsPos > 0L
    // Tuile : 6 + 5 + 29 = 40 dp (TILE_BOTTOM), heures et LIVE dans la tuile avec 8 dp de marge en bas.
    BoxWithConstraints(modifier.fillMaxWidth().padding(top = if (bigTileOn) 6.dp else 8.dp, bottom = if (bigTileOn) 29.dp else 19.dp).height(5.dp)) {
        val w = maxWidth
        val sh = RoundedCornerShape(2.dp)
        Box(Modifier.fillMaxSize().clip(sh).background(Th.w(0x33)))
        // Replay : partie encore disponible jusqu'au direct (plus claire), puis la position (vive).
        if (behind) Box(Modifier.width(w * fLive).fillMaxHeight().clip(sh).background(Th.text.copy(alpha = 0.35f)))
        Box(Modifier.width(w * fPos).fillMaxHeight().clip(sh).background(Th.bar))
        if (behind) {
            Box(Modifier.align(Alignment.CenterStart).offset(x = w * fLive - 1.5.dp).requiredSize(3.dp, 13.dp).background(Color(0xFFE5484D)))
            Box(Modifier.align(Alignment.CenterStart).offset(x = w * fPos - 6.5.dp).requiredSize(13.dp).clip(Round).background(Th.w))
        }
        Text(hm(start), color = M_GRAY, fontSize = 11.sp, modifier = Modifier.align(Alignment.TopStart).below(7.dp))
        Text(hm(stop), color = M_GRAY, fontSize = 11.sp, modifier = Modifier.align(Alignment.TopEnd).below(7.dp))
        if (canTs) {
            val lab = if (behind) "−" + barDur(nowMs - tsPos) else tr("NOW")
            val f = if (behind) fPos else fLive
            Text(
                lab, color = Th.text, fontSize = 11.sp, fontWeight = FontWeight.Bold, maxLines = 1, softWrap = false,
                modifier = Modifier.align(Alignment.TopStart).below(7.dp, x = (w * f - 22.dp).coerceIn(40.dp, (w - 90.dp).coerceAtLeast(40.dp)))
            )
        } else if (noTsMsg) {
            Text(
                tr("Timeshift is off · start it in Settings"), color = Th.text.copy(alpha = 0.85f), fontSize = 9.sp, fontWeight = FontWeight.Medium, maxLines = 1, softWrap = false,
                modifier = Modifier.align(Alignment.TopCenter).below(4.dp)
            )
        }
    }
}


private val PANEL_H = 112.dp
// Portée de recomposition à part : ce qui est lu dedans (sélection, panneau) ne fait recomposer que ce bloc.
@Composable
private fun RowScopeOnly(content: @Composable () -> Unit) { content() }
private const val PANEL_MS = 250

// Détails du programme choisi, ouverts sous sa ligne (TiviMate / Sparkle) : vignette 16:9 à gauche, puis titre,
// épisode, horaire et 2 lignes de description (sans défilement).
@Composable
private fun DetailInline(pr: Prog?, nowMs: Long, lw: Dp, inVod: Boolean = false, logo: String = "") {
    Box {
    // Rappel de la touche, dans le coin en haut à droite : ≡ (Menu) ou Info ouvre la carte avec toute la description.
    if (pr != null) InfoHint(Modifier.align(Alignment.TopEnd).padding(top = 8.dp, end = 36.dp))
    Row(Modifier.fillMaxWidth().height(PANEL_H)) {
        Spacer(Modifier.width(lw))
        Row(
            // Vignette alignée sur le bord gauche des tuiles.
            Modifier.weight(1f).fillMaxHeight().padding(start = 6.dp, top = 8.dp, bottom = 8.dp, end = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(Modifier.fillMaxHeight().aspectRatio(16f / 9f).clip(RoundedCornerShape(7.dp))) {
                // Même fond que l'accueil quand la vignette manque : couleurs du logo de la chaîne, symbole du genre.
                if (pr == null || pr.icon.isBlank()) ArtBg(logo = logo, cat = pr?.cat.orEmpty(), title = pr?.title.orEmpty())
                else ProgPic(pr.icon, Modifier.fillMaxSize()) { ArtBg(logo = logo, cat = pr.cat, title = pr.title) }
            }
            // Marge à droite : la description s'arrête avant le fondu du bord droit.
            Column(Modifier.weight(1f).padding(start = 14.dp, end = 44.dp)) {
                Row(Modifier.padding(end = 48.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        pr?.title ?: tr("No information"), color = Th.text, fontSize = 18.sp, fontWeight = FontWeight.Bold,
                        maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false)
                    )
                    // Disponible dans le VOD : même badge que le bandeau d'info (Lecture ▶ de la télécommande l'ouvre).
                    if (inVod) VodBadge(Modifier.padding(start = 8.dp))
                    if (pr != null && pr.sub.isNotBlank() && pr.sub != pr.desc) {
                        Text(
                            "  " + pr.sub, color = Th.text.copy(alpha = 0.85f), fontSize = 14.sp, fontWeight = FontWeight.Medium,
                            maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false)
                        )
                    }
                }
                if (pr != null) {
                    Row(Modifier.padding(top = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text("${dayHm(pr.start)} - ${hm(pr.stop)}", color = G_GOLD, fontSize = 13.sp, fontWeight = FontWeight.Bold, maxLines = 1, softWrap = false)
                        if (pr.start <= nowMs && nowMs < pr.stop) Bar(fracOf(pr, nowMs), Modifier.padding(start = 10.dp).width(90.dp), 4.dp)
                        if (pr.cat.isNotBlank()) Text(
                            "   " + pr.cat, color = Th.text.copy(alpha = 0.7f), fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis
                        )
                    }
                    val d = remember(pr.desc) { dropCredits(pr.desc).replace('\n', ' ') }
                    if (d.isNotBlank()) Text(
                        d, color = Th.text.copy(alpha = 0.9f), fontSize = 13.sp, lineHeight = 17.sp,
                        maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 4.dp)
                    )
                }
            }
        }
    }
    }
}

// Trou du guide : même tuile que les autres, « No information », non sélectionnable.
// Tuile légère (pendant l'appui maintenu Haut / Bas) : même aspect qu'une tuile non choisie, mais un simple dessin
// (pas de sélection, pas d'actions, pas d'animations) -> beaucoup moins de travail pour chaque chaîne qui entre à l'écran.
@Composable
private fun LightBlock(p: Prog?, x: Dp, w: Dp, nowMs: Long, mark: String, scroll: () -> Int) {
    val xPx = with(LocalDensity.current) { x.roundToPx() }
    val live = p != null && p.start <= nowMs && nowMs < p.stop
    val past = p != null && p.stop <= nowMs
    Box(
        Modifier.offset(x = x).width(w).fillMaxHeight().padding(horizontal = 3.dp, vertical = 4.dp)
            .then(if (Th.atelier) Modifier.artTile(RoundedCornerShape(9.dp, tileSeed(p)), live, false) else Modifier
            .clip(RoundedCornerShape(9.dp))
            .background(if (live) Th.cellLive.copy(alpha = 0.97f) else (if (Th.white) Color(0xFFDDE1E7) else Th.cell).copy(alpha = 0.96f))
            .glassEdge(RoundedCornerShape(9.dp), 0f)
            .then(if (live) Modifier.background(Th.wash(G_GOLD, 0.13f)) else Modifier))
            .padding(horizontal = 10.dp),
        contentAlignment = Alignment.CenterStart
    ) {
        Row(
            Modifier.layout { m, c ->
                // Titre collant au bord visible, comme les tuiles complètes.
                val want = (scroll() - xPx).coerceIn(0, c.maxWidth)
                val pl = m.measure(c.copy(minWidth = 0, maxWidth = (c.maxWidth - want).coerceAtLeast(0)))
                val sh = want.coerceAtMost((c.maxWidth - pl.width).coerceAtLeast(0))
                layout(pl.width, pl.height) { pl.place(sh, 0) }
            },
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (mark == "R") ReplayIcon(Th.sel, 12.dp, Modifier.padding(end = 6.dp))
            else if (mark == "REC") RecTag(Modifier.padding(end = 7.dp))
            else if (mark == "●") RecRing(Modifier.padding(end = 6.dp))
            Text(
                (if (mark.isNotEmpty() && mark != "●" && mark != "R" && mark != "REC") "$mark " else "") + (p?.title ?: tr("No information")),
                color = if (past) M_GRAY else Th.text, fontSize = 14.sp, fontWeight = FontWeight.Bold,
                maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun GapTile(x: Dp, w: Dp, scroll: () -> Int = { 0 }) {
    // Coupée à gauche : « ‹ No information » reste lisible au bord visible, comme les titres des programmes.
    val xPx = with(LocalDensity.current) { x.roundToPx() }
    val cutLeft by remember(xPx) { derivedStateOf { scroll() > xPx + 2 } }
    Box(
        Modifier.offset(x = x).width(w).fillMaxHeight().padding(horizontal = 3.dp, vertical = 4.dp)
            .then(if (Th.atelier) Modifier.artTile(RoundedCornerShape(9.dp, w.value.toInt() % 97), false, false) else Modifier.clip(RoundedCornerShape(9.dp)).background(Th.cell.copy(alpha = 0.96f))
            .glassEdge(RoundedCornerShape(9.dp), 0f)).padding(horizontal = 10.dp),
        contentAlignment = Alignment.CenterStart
    ) {
        if (w > 70.dp) Text(
            (if (cutLeft) "‹  " else "") + tr("No information"), color = M_GRAY, fontSize = 14.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis,
            modifier = Modifier.layout { m, c ->
                val want = (scroll() - xPx).coerceIn(0, c.maxWidth)
                val pl = m.measure(c.copy(minWidth = 0, maxWidth = (c.maxWidth - want).coerceAtLeast(0)))
                val sh = want.coerceAtMost((c.maxWidth - pl.width).coerceAtLeast(0))
                layout(pl.width, pl.height) { pl.place(sh, 0) }
            }
        )
    }
}


// Découpe de la zone des programmes : bord gauche arrondi (rayon des tuiles, dans la hauteur des tuiles), le reste plein
// (la ligne « maintenant » reste continue d'une ligne à l'autre).
private val GridLeftClip = object : androidx.compose.ui.graphics.Shape {
    override fun createOutline(size: androidx.compose.ui.geometry.Size, layoutDirection: androidx.compose.ui.unit.LayoutDirection, density: androidx.compose.ui.unit.Density): androidx.compose.ui.graphics.Outline {
        val r = with(density) { 9.dp.toPx() }
        val v = with(density) { 4.dp.toPx() }
        val p = androidx.compose.ui.graphics.Path()
        p.addRoundRect(
            androidx.compose.ui.geometry.RoundRect(
                0f, v, size.width, size.height - v,
                topLeftCornerRadius = cornerR(r), bottomLeftCornerRadius = cornerR(r)
            )
        )
        p.addRect(androidx.compose.ui.geometry.Rect(r, 0f, size.width, size.height))
        return androidx.compose.ui.graphics.Outline.Generic(p)
    }
}


// ---------------------------------------------------------------------------------------------------------------
// Barre de lecture commune au bandeau d'info (zapping) et au mini lecteur (OK) : exactement la même mise en page,
// seul le côté droit change (carte « NEXT » ou boutons). Grande vignette 16:9 qui dépasse un peu en haut de la tuile,
// ligne de la chaîne + LIVE, titre, horaires en pastille, barre avec curseur et « ● LIVE › » dessous.
// Dégradé noir sous la tuile, de plus en plus sombre vers le bas de l'écran.
// ---------------------------------------------------------------------------------------------------------------
private val PB_TILE_H = 118.dp
private val PB_PIC_H = 100.dp
private val PB_PIC_W = PB_PIC_H * 16f / 9f
private val PB_RISE = 12.dp

@Composable
fun PlayBar(
    c: Channel, num: Int, sp: Prog?, live: Boolean, nowMs: Long, badges: List<String>, inVod: Boolean,
    canTs: Boolean, tsPos: Long, noTsMsg: Boolean = false,
    textMod: Modifier = Modifier,
    right: @Composable () -> Unit
) {
    Column(
        Modifier.fillMaxWidth()
            // Dégradé plus haut et plus sombre vers le bas de l'écran.
            .background(Fade.bottom())
            .padding(top = 140.dp)
    ) {
        Box(Modifier.fillMaxWidth().padding(start = 24.dp, end = 24.dp, bottom = 12.dp).height(PB_TILE_H + PB_RISE)) {
            // La tuile
            Box(
                Modifier.align(Alignment.BottomStart).fillMaxWidth().height(PB_TILE_H)
                    .clip(RoundedCornerShape(16.dp)).background(BIG_TILE).glassEdge(RoundedCornerShape(16.dp)).neonEdge(RoundedCornerShape(16.dp))
                    // Éclat en haut à droite et en bas à gauche (avant : en haut à gauche, caché derrière la vignette).
                    .edgeLight(RoundedCornerShape(16.dp), mirror = true)
            )
            // Vignette 16:9, un peu plus haute que la tuile (dépasse en haut)
            Box(
                Modifier.align(Alignment.TopStart).padding(start = 14.dp).size(PB_PIC_W, PB_PIC_H)
                    .clip(RoundedCornerShape(12.dp)).background(Th.cardBg)
                    .softEdge(RoundedCornerShape(12.dp), Th.edge(0.22f))
            ) {
                val picKey = if (sp != null && sp.icon.isNotBlank()) sp.icon else "art|${c.id}|${sp?.title.orEmpty()}"
                androidx.compose.animation.Crossfade(targetState = picKey, animationSpec = androidx.compose.animation.core.tween(200), label = "pbpic") { k ->
                    if (k.startsWith("art|")) ArtBg(logo = c.icon, cat = sp?.cat.orEmpty(), title = sp?.title.orEmpty())
                    else ProgPic(k, Modifier.fillMaxSize()) { ArtBg(logo = c.icon, cat = sp?.cat.orEmpty(), title = sp?.title.orEmpty()) }
                }
            }
            // Contenu de la tuile
            Column(
                Modifier.align(Alignment.BottomStart).fillMaxWidth().height(PB_TILE_H)
                    .padding(start = 14.dp + PB_PIC_W + 18.dp, end = 16.dp, top = 8.dp, bottom = 4.dp)
            ) {
                Row(Modifier.fillMaxWidth().weight(1f)) {
                    Column(textMod.weight(1f)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            if (c.icon.isNotBlank()) AsyncImage(
                                model = c.icon, contentDescription = null, colorFilter = invFilter(c.invert),
                                modifier = Modifier.height(18.dp).widthIn(max = 44.dp).padding(end = 8.dp).logoPlate(), contentScale = ContentScale.Fit
                            )
                            Text(
                                (if (num > 0) "%03d - ".format(num) else "") + niceName(c.name), color = Th.w, fontSize = 15.sp,
                                fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false)
                            )
                            // Pastille NOW (discrète : la barre et le temps restant le disent déjà) ; plus de pastille LIVE rouge (pas fiable).
                            if (live) Text(
                                tr("NOW"), color = Th.text, fontSize = 10.sp, fontWeight = FontWeight.SemiBold, lineHeight = 12.sp, maxLines = 1, softWrap = false,
                                modifier = Modifier.padding(start = 10.dp).clip(RoundedCornerShape(50)).then(if (Th.atelier) Modifier.artRest(RoundedCornerShape(50)) else Modifier.background(Th.w(0x2B))).padding(horizontal = 8.dp, vertical = 2.dp)
                            )
                            if ((live || sp == null) && c.id in RecNow.ids) RecTag(Modifier.padding(start = 8.dp))
                            if (c.arch > 0) ReplayIcon(Th.sel, 12.dp, Modifier.padding(start = 8.dp))
                            if (inVod) VodBadge(Modifier.padding(start = 6.dp))
                        }
                        if (sp == null) {
                            Text(tr("No guide information"), color = Th.sub, fontSize = 20.sp, modifier = Modifier.padding(top = 4.dp))
                        } else {
                            Text(sp.title, color = Th.text, fontSize = 19.sp, lineHeight = 23.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 1.dp))
                            // Pastille des horaires : son fond déborde à gauche, le texte reste aligné sur le titre ;
                            // badges centrés sur la même ligne que les heures.
                            Row(
                                // Hauteur fixe assez grande pour les heures et les badges : rien n'est coupé, tout est centré sur une ligne.
                                Modifier.padding(top = 3.dp).offset(x = (-8).dp).height(24.dp).clip(RoundedCornerShape(6.dp)).background(if (Th.tinted || Th.atelier) Color.Transparent else if (Th.white) Th.w(0x14) else Color(0x59000000))
                                    .padding(horizontal = 8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text("${hm(sp.start)} - ${hm(sp.stop)}", color = Th.text, fontSize = 15.sp, lineHeight = 18.sp, maxLines = 1, softWrap = false)
                                if (sp.start <= nowMs && nowMs < sp.stop) {
                                    Text("   +" + barDur(sp.stop - nowMs), color = Th.sel, fontSize = 15.sp, lineHeight = 18.sp, maxLines = 1, softWrap = false)
                                } else if (sp.start > nowMs) {
                                    Text("   in " + barDur(sp.start - nowMs), color = Th.sub, fontSize = 15.sp, lineHeight = 18.sp, maxLines = 1, softWrap = false)
                                }
                                if (badges.isNotEmpty()) Spacer(Modifier.width(4.dp))
                                for (b in badges) Badge(b)
                            }
                        }
                    }
                    Box(Modifier.padding(start = 12.dp)) { right() }
                }
                Spacer(Modifier.height(6.dp))
                if (sp != null) PbTimeline(sp.start, sp.stop, nowMs, canTs && sp.start <= nowMs && nowMs < sp.stop, tsPos, noTsMsg)
                else Spacer(Modifier.height(30.dp))
            }
        }
    }
}

// Barre de progression : début à gauche, fin à droite, curseur rond à la position, « ● LIVE › » (ou le retard) dessous.
@Composable
private fun PbTimeline(start: Long, stop: Long, nowMs: Long, canTs: Boolean, tsPos: Long, noTsMsg: Boolean) {
    val len = (stop - start).coerceAtLeast(1L).toFloat()
    val fLive = ((nowMs - start) / len).coerceIn(0f, 1f)
    val behind = tsPos > 0L && tsPos < nowMs - 30000L
    val fPos = if (behind) ((tsPos - start) / len).coerceIn(0f, 1f) else fLive
    // Sans les heures aux deux bouts (elles sont déjà dans la pastille) : barre sur toute la largeur, comme le mini guide Sky Q.
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val w = maxWidth
        Column(Modifier.fillMaxWidth()) {
            Box(Modifier.fillMaxWidth().height(12.dp)) {
                val sh = RoundedCornerShape(2.dp)
                if (Th.atelier) HandLine(fPos, Modifier.fillMaxSize(), ring = start <= nowMs && nowMs < stop, upTo = if (behind) fLive else 0f)
                else {
                Box(Modifier.align(Alignment.CenterStart).fillMaxWidth().height(4.dp).clip(sh).background(Th.w(0x33)))
                if (behind) Box(Modifier.align(Alignment.CenterStart).width(w * fLive).height(4.dp).clip(sh).background(Th.text.copy(alpha = 0.35f)))
                Box(Modifier.align(Alignment.CenterStart).width(w * fPos).height(4.dp).clip(sh).background(Th.bar))
                if (start <= nowMs && nowMs < stop) Box(
                    Modifier.align(Alignment.CenterStart).offset(x = (w * fPos - 6.dp).coerceIn(0.dp, w - 12.dp)).size(12.dp).clip(Round)
                        .background(Th.sel).softEdge(Round, Th.edge(0.85f), 2.dp)
                )
                }
            }
            // Sous le curseur : « ● LIVE › » ou le retard ; sans replay, le message ⏪ ⏩ (ligne assez haute : jamais coupé).
            Box(Modifier.fillMaxWidth().height(15.dp)) {
                if (canTs) {
                    Text(
                        // Au direct : « NOW » (plus de « LIVE » rouge en dehors de Football).
                        if (behind) "−" + barDur(nowMs - tsPos) else tr("NOW") + " ›", color = Th.text,
                        fontSize = 11.sp, fontWeight = FontWeight.Bold, maxLines = 1, softWrap = false, lineHeight = 13.sp,
                        modifier = Modifier.offset(x = (w * fPos - 22.dp).coerceIn(0.dp, (w - (if (Lang.code == "en") 60.dp else 76.dp)).coerceAtLeast(0.dp)))
                    )
                } else if (noTsMsg) {
                    Text(
                        tr("Timeshift is off · start it in Settings"), color = Th.text.copy(alpha = 0.85f), fontSize = 10.sp, lineHeight = 13.sp,
                        maxLines = 1, softWrap = false, modifier = Modifier.align(Alignment.Center)
                    )
                }
            }
        }
    }
}

// Durée lisible, partout la même (barre d'info, accueil, guide, listes, films) : « 45 min », « 2 h », « 2 h 15 min ».
fun barDur(ms: Long): String {
    val m = (ms / 60000L).coerceAtLeast(0L)
    return if (m < 60) "$m min" else "${m / 60} h" + (if (m % 60 > 0) " ${m % 60} min" else "")
}

// Carte « NEXT · 14:30 » du bandeau d'info (même place que les boutons du mini lecteur).
@Composable
fun NextCard(n: Prog?, logo: String = "") {
    if (n == null) return
    Row(
        // 16 dp au-dessus et à droite, 15 dp jusqu'à la barre : bien posée dans le coin, comme les boutons du mini lecteur.
        Modifier.padding(top = 8.dp).width(250.dp).height(60.dp).clip(RoundedCornerShape(10.dp)).then(if (Th.atelier) Modifier.artRest(RoundedCornerShape(10.dp)) else Modifier.background(Th.w(0x33)).softEdge(RoundedCornerShape(10.dp), Th.edge(0.10f))).padding(8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(Modifier.fillMaxHeight().aspectRatio(16f / 9f).clip(RoundedCornerShape(6.dp)).background(Th.cardBg).then(if (Th.atelier) Modifier.pencilEdge(RoundedCornerShape(6.dp), 1f) else Modifier)) {
            if (n.icon.isNotBlank()) ProgPic(n.icon, Modifier.fillMaxSize()) { ArtBg(logo = logo, cat = n.cat, title = n.title) }
            else ArtBg(logo = logo, cat = n.cat, title = n.title)
        }
        Column(Modifier.weight(1f).padding(start = 8.dp)) {
            Text(tr("NEXT") + " · ${hm(n.start)}", color = Th.sel, fontSize = 10.sp, fontWeight = FontWeight.Bold, maxLines = 1, lineHeight = 12.sp)
            Text(n.title, color = Th.text, fontSize = 13.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis, lineHeight = 15.sp)
            if (n.sub.isNotBlank()) Text(n.sub, color = Th.sub, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, lineHeight = 13.sp)
        }
        Text("\u203A", color = Th.sub, fontSize = 22.sp, modifier = Modifier.padding(start = 4.dp))
    }
}

// Bouton du mini lecteur : icône + nom dessous (même hauteur que la carte NEXT).
@Composable
private fun LabelBtn(kind: Int, label: String, selected: Boolean, onClick: () -> Unit) {
    // Comme Apple TV / Google TV : boutons ronds de même taille, icône seule ; le nom n'apparaît que sous le bouton choisi.
    Column(Modifier.width(34.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Box(
            Modifier.size(34.dp).clip(roundOf(kind))
                // Bouton choisi : couleur du thème (doré dans le thème d'origine), blanc seulement en Contraste élevé.
                .background(if (selected) (if (Th.white) Th.focusBg else if (Th.tinted) Th.focusBg else if (Th.solidFocus) Color(0xFFF2F2F2) else Th.sel) else Th.w(0x33)).cloth(selected, true)
                // Caravage : craie autour du bouton choisi, crayon autour des autres.
                .then(if (!Th.atelier) Modifier else if (selected) Modifier.artFrame(roundOf(kind)) else Modifier.pencilEdge(roundOf(kind), 1f))
                .clickable { onClick() },
            contentAlignment = Alignment.Center
        ) {
            CtrlIcon(kind, if (selected) (if (Th.white) Color.White else if (Th.atelier) pillInk() else Color(0xFF111111)) else Th.w.copy(alpha = 0.85f))
        }
        Text(
            trNav(label), color = Th.w.copy(alpha = if (selected) 0.95f else 0f), fontSize = 10.sp, lineHeight = 12.sp,
            fontWeight = FontWeight.SemiBold, maxLines = 1, softWrap = false,
            modifier = Modifier.padding(top = 4.dp).wrapContentWidth(unbounded = true)
        )
    }
}

// Glissement horizontal de la grille, touche maintenue : vitesse constante (une heure en 0,2 s), arrivée en douceur.
// Compté en images affichées : une image lente ne fait pas sauter la grille.
private class HourGlide {
    var pend = -1; var pendCh = 0      // programme déjà demandé (sa tuile n'est peut-être pas encore créée) et sa chaîne
    private var goal = 0
    private var left = 0f
    private var job: kotlinx.coroutines.Job? = null
    fun busy(px: Float) = job?.isActive == true && left > px
    fun stop() { job?.cancel() }
    // Appui simple : un seul glissement d'un tiers de seconde, compté en images affichées (comme l'accueil).
    // Un nouvel appui repart de l'endroit où la grille se trouve, sans attendre la fin.
    suspend fun slide(hs: androidx.compose.foundation.ScrollState, x: Int, ms: Float = 340f) {
        val from = hs.value
        val dist = (x.coerceIn(0, hs.maxValue) - from).toFloat()
        if (dist == 0f) return
        hs.scroll {
            var last = androidx.compose.runtime.withFrameNanos { it }
            var t = 0f
            var done = 0f
            while (t < ms) {
                val n = androidx.compose.runtime.withFrameNanos { it }
                t += ((n - last) / 1_000_000f).coerceIn(0f, 17f)
                last = n
                val k = (t / ms).coerceAtMost(1f)
                val at = dist * (1f - (1f - k) * (1f - k))      // part tout de suite, ralentit à l'arrivée
                scrollBy(at - done)
                done = at
            }
        }
    }
    fun to(scope: kotlinx.coroutines.CoroutineScope, hs: androidx.compose.foundation.ScrollState, x: Int, speed: Float) {
        goal = x.coerceIn(0, hs.maxValue)
        left = kotlin.math.abs(goal - hs.value).toFloat()
        if (job?.isActive == true) return
        job = scope.launch {
            hs.scroll {
                var last = androidx.compose.runtime.withFrameNanos { it }
                var vel = 0f
                while (true) {
                    val n = androidx.compose.runtime.withFrameNanos { it }
                    val dt = ((n - last) / 1_000_000f).coerceIn(0f, 34f)
                    last = n
                    val d = (goal - hs.value).toFloat()
                    val a = kotlin.math.abs(d)
                    left = a
                    if (a <= 1f) { scrollBy(d); break }
                    val want = minOf(speed, maxOf(a * 0.02f, 0.06f)) * (if (d > 0f) 1f else -1f)
                    vel += (want - vel) * (1f - kotlin.math.exp(-dt / 12f))
                    val mv = vel * dt
                    scrollBy(if (mv * d > 0f && kotlin.math.abs(mv) > a) d else mv)
                }
            }
        }
    }
}
