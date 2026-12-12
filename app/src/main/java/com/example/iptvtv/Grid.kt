@file:OptIn(ExperimentalFoundationApi::class, androidx.compose.ui.ExperimentalComposeUiApi::class)

package com.example.iptvtv

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.animateFloat
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.focusable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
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
    androidx.compose.foundation.Canvas(modifier.size(16.dp)) {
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
            6 -> {
                // Options de lecture (audio, sous-titres, image) : trois réglettes avec curseurs
                for ((y, x) in listOf(0.2f to 0.68f, 0.5f to 0.32f, 0.8f to 0.58f)) {
                    drawLine(col, O(w * 0.06f, h * y), O(w * 0.94f, h * y), sw * 0.9f, androidx.compose.ui.graphics.StrokeCap.Round)
                    drawCircle(col, w * 0.12f, O(w * x, h * y))
                }
            }
            else -> {
                val st = androidx.compose.ui.graphics.drawscope.Stroke(sw, cap = androidx.compose.ui.graphics.StrokeCap.Round)
                drawRoundRect(col, O(sw / 2, h * 0.14f), S(w - sw, h * 0.72f), androidx.compose.ui.geometry.CornerRadius(3.dp.toPx()), style = st)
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
        "IN YOUR VOD", color = Th.sel, fontSize = 8.sp, lineHeight = 10.sp, fontWeight = FontWeight.Bold, letterSpacing = 0.6.sp, maxLines = 1, softWrap = false,
        modifier = modifier.border(1.dp, Th.sel.copy(alpha = 0.8f), RoundedCornerShape(4.dp)).padding(horizontal = 5.dp, vertical = 0.dp)
    )
}

// Bouton « From the start » du mini lecteur (comme Sky / Google TV) : ouvre le titre dans Films / Séries.
@Composable
private fun VodBtn(selected: Boolean, onClick: () -> Unit) {
    val sh = RoundedCornerShape(17.dp)
    Row(
        Modifier.height(34.dp).clip(sh)
            .then(if (selected) Modifier.background(pillFill()).glassFrame(sh, width = 2.dp) else Modifier.glass(sh, 0f))
            .clickable { onClick() }
            .padding(horizontal = 14.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        CtrlIcon(0, if (selected) pillInk() else Th.text)
        Spacer(Modifier.width(6.dp))
        Text("From the start", color = if (selected) pillInk() else Th.text, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, softWrap = false)
    }
}

// Bouton rond avec icône ; la sélection est pilotée par le clavier (état "sel"), pas par le focus Compose.
@Composable
private fun CtrlCircle(kind: Int, selected: Boolean, onClick: () -> Unit) {
    Box(
        Modifier.size(34.dp).clip(CircleShape)
            .then(if (selected) Modifier.background(pillFill()).glassFrame(CircleShape, width = 2.dp) else Modifier.glass(CircleShape, 0f))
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
    canTs: Boolean = false, tsPos: Long = 0L, onTsKey: (Int, Int) -> Unit = { _, _ -> },
    stats: String = "",
    vodTitle: String? = null, onVod: () -> Unit = {}
) {
    DarkZone()
    val p = if (tsPos > 0L) (epg.progs[c.epgId]?.lastOrNull { it.start <= tsPos && tsPos < it.stop } ?: epg.now(c.epgId)) else epg.now(c.epgId)
    val rootFr = remember { FocusRequester() }
    var sel by remember { mutableStateOf(MiniNav.sel.also { MiniNav.sel = 0 }) }
    var noTsMsg by remember { mutableStateOf(MiniNav.noTs.also { MiniNav.noTs = false }) }
    LaunchedEffect(noTsMsg) { if (noTsMsg) { delay(2500); noTsMsg = false } }
    var playing by remember { mutableStateOf(isPlaying()) }
    LaunchedEffect(Unit) {
        delay(60)
        try { rootFr.requestFocus() } catch (ex: Exception) { }
    }
    fun press(i: Int) {
        when (i) {
            -1 -> onVod()
            0 -> onList()
            1 -> onGuide()
            2 -> { onToggle(); playing = isPlaying() }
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
                if (down) sel = (sel - 1).coerceAtLeast(if (vodTitle != null && p?.title == vodTitle) -1 else 0)
                true
            } else if (k == Key.DirectionRight) {
                if (down) sel = (sel + 1).coerceAtMost(3)
                true
            } else if (k == Key.DirectionUp || k == Key.ChannelUp) {
                if (down) onZapDir(1)
                true
            } else if (k == Key.DirectionDown || k == Key.ChannelDown) {
                if (down) onZapDir(-1)
                true
            } else if (k == Key.DirectionCenter || k == Key.Enter || k == Key.NumPadEnter) {
                if (it.type == KeyEventType.KeyUp) press(sel)
                true
            } else if (k == Key.MediaRewind || k == Key.MediaFastForward) {
                if (down) {
                    if (canTs) onTsKey(if (k == Key.MediaRewind) -1 else 1, it.nativeKeyEvent.repeatCount)
                    else if (it.nativeKeyEvent.repeatCount == 0) { noTsMsg = true; onKey() }
                }
                true
            } else if (k == Key.MediaPlayPause || k == Key.MediaPlay || k == Key.MediaPause) {
                if (down && it.nativeKeyEvent.repeatCount == 0) { onToggle(); playing = isPlaying() }
                true
            } else {
                false
            }
        }.focusRequester(rootFr).focusable()
    ) {
        Column(
            Modifier.align(Alignment.BottomStart).fillMaxWidth()
                .then(
                    if (bigTileOn) Modifier.bigTile().padding(start = 12.dp, end = 16.dp, top = 8.dp)
                    else Modifier.infoFadeSame().padding(start = 24.dp, end = 28.dp, top = 60.dp, bottom = 0.dp)
                )
        ) {
            val numC = channels.indexOfFirst { it.id == c.id } + 1
            Row(verticalAlignment = Alignment.CenterVertically) {
                // Boîte miniature : laisse apparaître la vidéo en direct en arrière-plan.
                Box(
                    Modifier.width(150.dp).height(84.dp)
                        .clip(RoundedCornerShape(9.dp))
                        .background(Color.Transparent)
                        .border(1.dp, Th.text.copy(alpha = 0.25f), RoundedCornerShape(9.dp))
                )
                Column(Modifier.width(96.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Text("$numC", color = Th.sel, fontSize = 32.sp, fontWeight = FontWeight.Medium, maxLines = 1)
                }
                Column(Modifier.weight(1f).height(88.dp), verticalArrangement = if (bigTileOn) Arrangement.Center else Arrangement.Top) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        if (c.icon.isNotBlank()) {
                            AsyncImage(
                                model = c.icon, contentDescription = null, colorFilter = invFilter(c.invert),
                                modifier = Modifier.height(20.dp).widthIn(max = 48.dp).padding(end = 8.dp),
                                contentScale = ContentScale.Fit
                            )
                        }
                        if (bigTileOn) Text(niceName(c.name), color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                        else OutlinedName(niceName(c.name), 15.sp, Modifier.weight(1f, fill = false))
                        if (c.arch > 0) ReplayIcon(Th.sel, 12.dp, Modifier.padding(start = 8.dp))
                        if (vodTitle != null && p?.title == vodTitle) VodBadge(Modifier.padding(start = 10.dp))
                    }
                    if (p == null) {
                        Text("No guide information", color = M_GRAY, fontSize = 20.sp, modifier = Modifier.padding(top = 4.dp))
                    } else {
                        Text(p.title, color = Th.text, fontSize = 19.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 2.dp)) {
                            Text("${hm(p.start)} - ${hm(p.stop)}", color = Th.text, fontSize = 15.sp, style = TXT_SH)
                            val left = ((p.stop - nowMs) / 60000L).coerceAtLeast(0)
                            Text("   +$left min", color = Th.sel, fontSize = 14.sp, maxLines = 1, softWrap = false)
                            if (stats.isNotBlank()) {
                                Spacer(Modifier.width(6.dp))
                                for (b in stats.split(" · ")) if (b.isNotBlank()) Badge(b)
                            }
                        }
                    }
                }
                Row(Modifier.padding(start = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                    if (vodTitle != null && p?.title == vodTitle) {
                        VodBtn(sel == -1) { sel = -1; press(-1) }
                        Spacer(Modifier.width(10.dp))
                    }
                    CtrlCircle(4, sel == 0) { sel = 0; press(0) }
                    Spacer(Modifier.width(10.dp))
                    CtrlCircle(5, sel == 1) { sel = 1; press(1) }
                    Spacer(Modifier.width(10.dp))
                    CtrlCircle(if (playing) 0 else 1, sel == 2) { sel = 2; press(2) }
                    Spacer(Modifier.width(10.dp))
                    CtrlCircle(6, sel == 3) { sel = 3; press(3) }
                }
            }
            if (p != null) {
                ProgTimeline(p.start, p.stop, nowMs, canTs, tsPos, noTsMsg)
            } else {
                Spacer(Modifier.height(if (bigTileOn) TILE_BOTTOM else 32.dp))
            }
        }
    }
}

// ---------------------------------------------------------------------------
// Guide graphique (grille horaire)
// ---------------------------------------------------------------------------
object GuideState {
    var cat: String = ""
    var keep = false
    var kCat = ""; var kCh = Int.MIN_VALUE; var kProg = 0L; var kIdx = 0; var kOff = 0; var kH = 0
}

private const val DPM = 4

private const val SHORT_MS = 6 * 60000L
private fun mergeShorts(l: List<Prog>): List<Prog> {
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
                title = if (same) p.title else "${g.size} short programmes",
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

object GuideDays {
    val CHOICES = listOf(36, 72, 120, 168, 0)
    var hours by mutableStateOf(168)
    fun load(ctx: android.content.Context) { hours = ctx.getSharedPreferences("guide_days", 0).getInt("h", 168) }
    fun set(ctx: android.content.Context, h: Int) { hours = h; ctx.getSharedPreferences("guide_days", 0).edit().putInt("h", h).apply() }
    val aheadMs: Long get() = (if (hours <= 0) 30 * 24 else hours) * 3600000L
    fun label(h: Int): String = when (h) { 0 -> "All"; 36 -> "1.5 days"; else -> "${h / 24} days" }
}

private val LW = 236.dp
private val ACCENT: Color get() = Th.sel
private val G_GOLD: Color get() = Th.sel

@Composable
private fun GChip(label: String, selected: Boolean, onLong: (() -> Unit)? = null, req: FocusRequester? = null, onFocused: () -> Unit = {}, active: Boolean = true, onBlur: () -> Unit = {}, onClick: () -> Unit) {
    var f by remember { mutableStateOf(false) }
    val fired = remember { booleanArrayOf(true) }
    Box(
        Modifier.zIndex(if (f) 1f else 0f)
            .onFocusChanged { val was = f; f = it.isFocused; if (it.isFocused) onFocused() else if (was) onBlur() }
            .then(if (req != null) Modifier.focusRequester(req) else Modifier)
            .onPreviewKeyEvent { if (onLong == null) false else okLong(it, fired, onClick, onLong) }
            .clickable(remember { androidx.compose.foundation.interaction.MutableInteractionSource() }, null) { onClick() }
            .padding(horizontal = 2.dp)
    ) {
        PillTab(label, selected, f, active = active)
    }
}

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

@Composable
fun ReplayBadge(modifier: Modifier = Modifier) {
    Box(modifier.size(20.dp).clip(CircleShape).background(Color(0xA6000000)), contentAlignment = Alignment.Center) {
        ReplayIcon(Th.sel, 11.dp)
    }
}

@Composable
fun ReplayIcon(col: Color, s: Dp, modifier: Modifier = Modifier) {
    androidx.compose.foundation.Canvas(modifier.size(s)) {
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

@Composable
private fun GBlock(
    p: Prog?, x: Dp, w: Dp, nowMs: Long, req: FocusRequester?, mark: String,
    onSel: () -> Unit, onPlay: () -> Unit, onLong: () -> Unit
) {
    var f by remember { mutableStateOf(false) }
    val fired = remember { booleanArrayOf(true) }
    val live = p != null && p.start <= nowMs && nowMs < p.stop
    val past = p != null && p.stop <= nowMs
    var marq by remember { mutableStateOf(false) }
    LaunchedEffect(f) {
        marq = false
        if (f) { delay(600); marq = true }
    }
    Box(
        Modifier.offset(x = x).width(w).fillMaxHeight().padding(horizontal = 3.dp, vertical = 4.dp)
            .zIndex(if (f) 1f else 0f)
            .graphicsLayer { val s = if (f) 1.05f else 1f; scaleX = s; scaleY = s }
            .clip(RoundedCornerShape(9.dp))
            .background(if (live) Th.cellLive.copy(alpha = 0.97f) else Th.cell.copy(alpha = 0.96f))
            .glassEdge(RoundedCornerShape(9.dp), if (f) 1f else 0f)
            .then(if (live) Modifier.background(G_GOLD.copy(alpha = 0.13f)) else Modifier)
            .then(if (f) Modifier.background(if (Th.solidFocus) Th.focusBg else Color(0x5CFFFFFF)) else Modifier)
            .then(if (f) Modifier.background(Brush.verticalGradient(0f to Color.White.copy(alpha = 0.14f), 0.45f to Color.Transparent)) else Modifier)
            .then(
                if (f) Modifier.border(
                    3.dp,
                    Brush.linearGradient(
                        if (Th.solidFocus) listOf(Color(0xFF6E7C92), Color(0xFFDCE3EE), Color(0xFF55627A), Color(0xFFAEB9C9))
                        else listOf(Th.sel, androidx.compose.ui.graphics.lerp(Th.sel, Color.White, 0.65f), Th.sel, androidx.compose.ui.graphics.lerp(Th.sel, Color.White, 0.35f)),
                        start = androidx.compose.ui.geometry.Offset.Zero, end = androidx.compose.ui.geometry.Offset.Infinite
                    ),
                    RoundedCornerShape(9.dp)
                ) else Modifier
            )
            .then(if (req != null) Modifier.focusRequester(req) else Modifier)
            .onFocusChanged { f = it.isFocused; if (it.isFocused) onSel() }
            .onPreviewKeyEvent { okLong(it, fired, onPlay, onLong) }
            .clickable { onPlay() }
            .padding(horizontal = 10.dp),
        contentAlignment = Alignment.CenterStart
    ) {
        Column(verticalArrangement = Arrangement.Center) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (mark == "R") {
                    ReplayIcon(if (f && Th.solidFocus) Th.focusText else Th.sel, 12.dp, Modifier.padding(end = 6.dp))
                } else if (mark == "●") {
                    val tr = androidx.compose.animation.core.rememberInfiniteTransition(label = "recdot")
                    val a by tr.animateFloat(
                        1f, 0.15f,
                        androidx.compose.animation.core.infiniteRepeatable(
                            androidx.compose.animation.core.tween(650),
                            androidx.compose.animation.core.RepeatMode.Reverse
                        ), label = "recdotA"
                    )
                    Box(Modifier.padding(end = 6.dp).size(9.dp).graphicsLayer { alpha = a }
                        .clip(androidx.compose.foundation.shape.CircleShape).background(Color(0xFFE5242B)))
                }
                Text(
                    (if (mark.isNotEmpty() && mark != "●" && mark != "R") "$mark " else "") + (p?.title ?: "No information"),
                    color = if (f && Th.solidFocus) Color(0xFF0E1116) else if (past && !f) M_GRAY else Th.text,
                    fontSize = 14.sp, fontWeight = if (f) FontWeight.ExtraBold else FontWeight.Bold, maxLines = 1, softWrap = false,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false)
                )
            }
        }
    }
}

// Détails du programme sélectionné, en haut du guide (cadre miniature à gauche, textes à droite).
@Composable
private fun DetailTop(selProvider: () -> Pair<Channel, Prog?>?, nowMs: Long) {
    val live = selProvider()
    var shown by remember { mutableStateOf(live) }
    LaunchedEffect(live) {
        if (shown != live) { delay(150); shown = live }
    }
    val sp = shown
    Row(
        Modifier.fillMaxWidth().height(132.dp)
            .background(Brush.horizontalGradient(0f to Color(0xCC000000), 0.7f to Color(0x99000000), 1f to Color(0x33000000)))
            .padding(start = 24.dp, end = 24.dp, top = 6.dp, bottom = 10.dp)
    ) {
        if (sp == null) return@Row
        val sch = sp.first
        val pr = sp.second
        // Cadre miniature : fenêtre transparente sur le direct en arrière-plan.
        Box(
            Modifier.fillMaxHeight().aspectRatio(16f / 9f)
                .clip(RoundedCornerShape(10.dp))
                .background(Color.Transparent)
                .border(1.dp, Th.text.copy(alpha = 0.25f), RoundedCornerShape(10.dp))
        )
        Spacer(Modifier.width(18.dp))
        Column(Modifier.weight(1f).fillMaxHeight()) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(niceName(sch.name), color = Th.text.copy(alpha = 0.8f), fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.widthIn(max = 260.dp))
                if (pr != null) {
                    Text("  ·  ", color = Th.text.copy(alpha = 0.8f), fontSize = 13.sp)
                    if (pr.start <= nowMs && nowMs < pr.stop) {
                        Text(dayHm(pr.start), color = G_GOLD, fontSize = 13.sp, fontWeight = FontWeight.Bold, maxLines = 1, softWrap = false)
                        Bar(fracOf(pr, nowMs), Modifier.padding(horizontal = 10.dp).width(130.dp), 6.dp)
                        Text("+${((pr.stop - nowMs) / 60000L).coerceAtLeast(0L)} min", color = Th.text.copy(alpha = 0.8f), fontSize = 13.sp, maxLines = 1, softWrap = false)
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
                pr?.title ?: "No information", color = Th.text, fontSize = 20.sp, fontWeight = FontWeight.Bold,
                maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 2.dp)
            )
            if (pr != null) {
                if (pr.sub.isNotBlank() && pr.sub != pr.desc) {
                    Text(pr.sub, color = Th.text.copy(alpha = 0.9f), fontSize = 13.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                SlowDesc(remember(pr.desc) { dropCredits(pr.desc) }, Modifier.padding(top = 4.dp).widthIn(max = 760.dp).fillMaxWidth().weight(1f))
            }
        }
    }
}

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
            if (max < lineDp * dens / 2f) break
            val dur = (max / dens * 1000f / 2.5f).toInt().coerceAtLeast(6000)
            try { st.animateScrollTo(max, androidx.compose.animation.core.tween(dur, easing = androidx.compose.animation.core.LinearEasing)) } catch (e: Exception) { if (e is kotlinx.coroutines.CancellationException) throw e }
            delay(6000)
            st.scrollTo(0)
            delay(6000)
        }
    }
    BoxWithConstraints(modifier) {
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
    onPlay: (Channel) -> Unit, onDvr: (Channel, Prog, String) -> Unit, onEdit: (Channel) -> Unit, onEditCat: (String) -> Unit, editing: Boolean = false, countryName: String = "", onCountry: () -> Unit = {},
    onCatchup: (Channel, Prog) -> Unit = { _, _ -> }, backDirect: Boolean = false, onBack: () -> Unit
) {
    var dvrFor by remember { mutableStateOf<Pair<Channel, Prog>?>(null) }
    var toast by remember { mutableStateOf<Pair<String, String>?>(null) }
    LaunchedEffect(toast) { if (toast != null) { delay(2200); toast = null } }
    val scope = rememberCoroutineScope()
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
    val nowSlot = remember { (System.currentTimeMillis() / slot) * slot }
    val pastMin = 0
    val winStart = nowSlot - pastMin * 60000L
    val guideMin = remember(epg, GuideDays.hours) {
        val end = epg.progs.values.maxOfOrNull { it.lastOrNull()?.stop ?: 0L } ?: 0L
        val real = ((end - nowSlot) / 60000L).toInt()
        real.coerceIn(TOTAL_MIN, (GuideDays.aheadMs / 60000L).toInt().coerceAtLeast(TOTAL_MIN))
    }
    val span = guideMin + pastMin
    val winEnd = winStart + span * 60000L
    val kept = remember { (GuideState.keep && RailNav.back.isNotEmpty() && RailNav.back != "guide").also { GuideState.keep = false } }
    var cat by remember {
        mutableStateOf(
            if (kept) GuideState.kCat
            else GuideState.cat.takeIf { c -> c.isEmpty() || chans.any { it.cat == c && it.id == current?.id } } ?: ""
        )
    }
    val played = remember { booleanArrayOf(false) }
    val play: (Channel) -> Unit = { ch -> GuideState.cat = cat; played[0] = true; onPlay(ch) }
    val cats = remember(chans) { chans.map { it.cat }.distinct() }
    if (cat.isNotEmpty() && cat !in cats) cat = ""
    val rows = remember(chans, cat) { if (cat.isEmpty()) chans else chans.filter { it.cat == cat } }
    val numOf = remember(chans) { chans.withIndex().associate { it.value.id to it.index + 1 } }
    val hs = rememberScrollState(if (kept) GuideState.kH else 0)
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
    val pfCtx = androidx.compose.ui.platform.LocalContext.current
    fun pfProgs(ch: Channel, now: Long): List<Prog> =
        mergeShorts((epg.progs[ch.epgId] ?: emptyList()).filter { it.stop > now && it.start < now + 12 * 3600000L })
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
    val rowsNow by rememberUpdatedState(rows)
    var catFirst by remember { mutableStateOf(true) }
    LaunchedEffect(cat) {
        if (catFirst) catFirst = false else try { ls.scrollToItem(0) } catch (e: Exception) { if (e is kotlinx.coroutines.CancellationException) throw e }
    }
    val mids = remember { floatArrayOf(-1f, -1f, 0f) }
    val rowPick = remember { HashMap<Int, (Float) -> FocusRequester>() }
    val chipState = androidx.compose.foundation.lazy.rememberLazyListState()
    var chipsFocus by remember { mutableStateOf(false) }
    val chipReq = remember { FocusRequester() }
    val chipJob = remember { arrayOfNulls<kotlinx.coroutines.Job>(1) }
    fun chipGo(c: String) {
        chipJob[0]?.cancel()
        if (cat != c) chipJob[0] = scope.launch { delay(300); cat = c }
    }
    var gridFocus by remember { mutableStateOf(false) }
    fun focusChips() {
        val ci = (if (cat.isEmpty()) 0 else (cats.indexOf(cat) + 1).coerceAtLeast(0)) + (if (countryName.isNotEmpty()) 1 else 0)
        scope.launch {
            val li = chipState.layoutInfo
            val it0 = li.visibleItemsInfo.firstOrNull { it.index == ci }
            val full = it0 != null && it0.offset >= li.viewportStartOffset && it0.offset + it0.size <= li.viewportEndOffset
            if (!full) try { chipState.scrollToItem((ci - 2).coerceAtLeast(0)) } catch (e: Exception) { if (e is kotlinx.coroutines.CancellationException) throw e }
            delay(60)
            try { chipReq.requestFocus() } catch (e: Exception) { }
        }
    }
    var lastChips by remember { mutableStateOf(false) }
    LaunchedEffect(chipsFocus, gridFocus) { if (chipsFocus) lastChips = true else if (gridFocus) lastChips = false }
    var wrapId by remember { mutableStateOf<Int?>(null) }
    var wrapProg by remember { mutableStateOf<Long?>(null) }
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
    BackHandler { if (gridFocus) focusChips() else if (backDirect) onBack() else RailNav.focusMenu?.invoke() ?: onBack() }
    LaunchedEffect(Unit) {
        snapshotFlow { sel?.first?.id }.collect { id ->
            if (id != null) {
                val idx = rowsNow.indexOfFirst { it.id == id }
                if (idx >= 0) {
                    val first = ls.firstVisibleItemIndex
                    val target = (idx - 3).coerceIn(0, (rowsNow.size - 7).coerceAtLeast(0))
                    if (target != first || ls.firstVisibleItemScrollOffset != 0) {
                        try { ls.scrollToItem(target) } catch (ex: Exception) { if (ex is kotlinx.coroutines.CancellationException) throw ex }
                    }
                }
            }
        }
    }
    val req = remember { FocusRequester() }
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
                    try { ls.scrollToItem((ix - 3).coerceIn(0, (now.size - 7).coerceAtLeast(0))) } catch (ex: Exception) { if (ex is kotlinx.coroutines.CancellationException) throw ex }
                    delay(150)
                    wrapId = tgt.id
                }
            }
        }
    }
    LaunchedEffect(pastMin) {
        if (pastMin > 0) {
            var n = 0
            while (hs.maxValue <= 0 && n < 60) { delay(16); n++ }
            try { hs.scrollTo(with(density) { (pastMin * DPM).dp.toPx().toInt() }) } catch (e: Exception) { if (e is kotlinx.coroutines.CancellationException) throw e }
        }
    }
    val userKey = remember { booleanArrayOf(false) }
    LaunchedEffect(Unit) {
        if (kept) return@LaunchedEffect
        delay(200)
        for (k in 0 until 25) {
            if (userKey[0]) break
            if (!gridFocus) try { req.requestFocus() } catch (ex: Exception) { }
            delay(80)
        }
    }
    val nowX = ((nowMs - winStart) / 60000f * DPM).dp

    Box(
        Modifier.fillMaxSize()
            .onPreviewKeyEvent { if (it.type == KeyEventType.KeyDown) userKey[0] = true; false }
            .background(Brush.verticalGradient(0f to Color(0xC8000000), 0.4f to Color(0xBF000000), 1f to Color(0xF0000000)))
            .background(Brush.horizontalGradient(0f to Color(0x66000000), 0.25f to Color(0x26000000), 0.62f to Color(0x26000000), 0.78f to Color(0x99000000), 1f to Color(0xB3000000)))
            .background(Brush.verticalGradient(0f to Color(0x99000000), 0.10f to Color(0x55000000), 0.18f to Color.Transparent))
    ) {
        Column(Modifier.fillMaxSize().padding(start = RAIL_W)) {
            Row(
                Modifier.fillMaxWidth().padding(start = 24.dp, end = 24.dp, top = 12.dp, bottom = 6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                PillTitle("Guide", nowMs)
                Spacer(Modifier.width(18.dp))
                PillBar(Modifier.weight(1f), fadeStart = chipState.canScrollBackward, fadeEnd = chipState.canScrollForward) {
                    LazyRow(
                        modifier = Modifier.fillMaxWidth().onFocusChanged { chipsFocus = it.hasFocus }.onPreviewKeyEvent { ev ->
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
                        if (countryName.isNotEmpty()) item { GCountry(countryName, onCountry) }
                        item { GChip("All", cat.isEmpty(), null, if (cat.isEmpty()) chipReq else null, { chipGo(""); scope.launch { try { chipState.animateScrollToItem(0) } catch (e: Exception) { if (e is kotlinx.coroutines.CancellationException) throw e } } }, chipsFocus, onBlur = { chipJob[0]?.cancel() }) { cat = "" } }
                        itemsIndexed(cats) { ci, c2 -> GChip(c2, cat == c2, { onEditCat(c2) }, if (cat == c2) chipReq else null, { chipGo(c2); scope.launch { try { chipState.animateScrollToItem((ci + 1 + (if (countryName.isNotEmpty()) 1 else 0) - 2).coerceAtLeast(0)) } catch (e: Exception) { if (e is kotlinx.coroutines.CancellationException) throw e } } }, chipsFocus, onBlur = { chipJob[0]?.cancel() }) { cat = c2 } }
                    }
                }
            }
            DetailTop({ sel }, nowMs)
            Row(Modifier.fillMaxWidth().height(26.dp)) {
                Spacer(Modifier.width(lw))
                Box(Modifier.weight(1f).fillMaxHeight().onSizeChanged { vw = it.width }.horizontalScroll(hs, enabled = false)) {
                    Box(Modifier.padding(start = 8.dp).width((span * DPM).dp).fillMaxHeight()) {
                        Text(
                            "ON NOW", color = ACCENT, fontSize = 12.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.sp,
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
                                val newDay = k > 0 && ymd.format(Date(t)) != ymd.format(Date(t - slot))
                                if (newDay) skipK = k + 1
                                Text(
                                    if (newDay) SimpleDateFormat("EEE d MMM, HH:mm", Locale.ENGLISH).format(Date(t)).uppercase()
                                    else if (ymd.format(Date(t)) != todayKey && Date(t).minutes == 0)
                                        SimpleDateFormat("EEE d, HH:mm", Locale.ENGLISH).format(Date(t)).uppercase()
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
            Row(Modifier.weight(1f).fillMaxWidth().background(Brush.verticalGradient(0f to Color(0x59000000), 0.12f to Color(0x8C000000), 1f to Color(0x8C000000)))) {
                Column(
                    Modifier.weight(1f).fillMaxHeight()
                        .graphicsLayer { compositingStrategy = androidx.compose.ui.graphics.CompositingStrategy.Offscreen }
                        .drawWithContent {
                            drawContent()
                            val fw = 4.dp.toPx()
                            drawRect(
                                Brush.horizontalGradient(listOf(Color.Black, Color.Transparent), startX = size.width - fw, endX = size.width),
                                blendMode = androidx.compose.ui.graphics.BlendMode.DstIn
                            )
                        }
                ) {
                    BoxWithConstraints(
                        Modifier.weight(1f).fillMaxWidth().onFocusChanged { gridFocus = it.hasFocus }.onPreviewKeyEvent { ev ->
                            val id = sel?.first?.id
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
                                mids[1] = if (mids[2] > 0f) -1f else mids[0].coerceIn(hs.value.toFloat(), (hs.value + vw).toFloat())
                            }
                            if (ev.type == KeyEventType.KeyDown && ev.key == Key.DirectionUp && id != null && rows.isNotEmpty() && id == rows.first().id) {
                                focusChips()
                                return@onPreviewKeyEvent true
                            }
                            if (ev.type == KeyEventType.KeyDown && (ev.key == Key.DirectionUp || ev.key == Key.DirectionDown) && id != null) {
                                val ri = rows.indexOfFirst { it.id == id }
                                val ti = if (ev.key == Key.DirectionUp) ri - 1 else ri + 1
                                val tr = rows.getOrNull(ti)
                                if (ri >= 0 && tr != null) {
                                    val pk = rowPick[tr.id]
                                    if (pk != null) {
                                        val ok = try { pk(mids[1]).requestFocus(); true } catch (e: Exception) { false }
                                        if (ok) return@onPreviewKeyEvent true
                                    }
                                }
                            }
                            if (ev.type == KeyEventType.KeyDown && rows.size > 1 && id != null &&
                                ev.key == Key.DirectionDown && id == rows.last().id
                            ) {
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
                        val rowH = maxHeight / 7
                        LazyColumn(state = ls, modifier = Modifier.fillMaxSize()) {
                            items(rows, key = { it.id }) { ch ->
                                val isCur = ch.id == current?.id
                                val rawProgs = epg.progs[ch.epgId]
                                val progs = remember(rawProgs, winStart, nowMs) { mergeShorts((rawProgs ?: emptyList()).filter { it.stop > nowMs && it.start < winEnd }) }
                                val rowReq = remember { FocusRequester() }
                                val rr = if (isCur) req else rowReq
                                val tgt = progs.indexOfFirst { it.start <= nowMs && nowMs < it.stop }.coerceAtLeast(0)
                                val preqs = remember(progs.size) { List(progs.size) { FocusRequester() } }
                                LaunchedEffect(wrapId) {
                                    if (wrapId == ch.id) {
                                        delay(80)
                                        val wp = wrapProg
                                        val pi = if (wp != null) progs.indexOfFirst { it.start == wp } else -1
                                        try { (if (pi >= 0 && pi != tgt) preqs[pi] else rr).requestFocus() } catch (ex: Exception) {
                                            try { rr.requestFocus() } catch (e2: Exception) { }
                                        }
                                        wrapId = null
                                        wrapProg = null
                                    }
                                }
                                val vwE = if (vw > 0) vw else 1800
                                val half = (vwE / 2).coerceAtLeast(1)
                                val chunk by remember(half) { derivedStateOf { hs.value / half } }
                                val loPx = (chunk - 2) * half
                                val hiPx = (chunk + 6) * half
                                Row(Modifier.fillMaxWidth().height(rowH)) {
                                    Row(
                                        Modifier.width(lw).fillMaxHeight().padding(start = 10.dp, top = 3.dp, bottom = 3.dp).clip(RoundedCornerShape(9.dp))
                                            .drawBehind { if (sel?.first?.id == ch.id) drawRect(G_GOLD.copy(alpha = 0.13f)) }
                                            .padding(start = 6.dp, end = 6.dp),
                                        horizontalArrangement = if (Th.guideCh == 2 && !showNums) Arrangement.Center else Arrangement.Start,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        if (showNums) {
                                            Text("${numOf[ch.id] ?: ""}", color = M_GRAY, fontSize = 12.sp, maxLines = 1, softWrap = false, modifier = Modifier.width(28.dp))
                                        }
                                        val gm = Th.guideCh
                                        val showLogo = gm != 1 && ch.icon.isNotBlank()
                                        val showName = gm != 2 || ch.icon.isBlank()
                                        if (showLogo) {
                                            Box(
                                                Modifier.size(if (gm == 2) 58.dp else 54.dp, if (gm == 2) 44.dp else 38.dp),
                                                contentAlignment = Alignment.Center
                                            ) {
                                                AsyncImage(
                                                    model = ch.icon, contentDescription = null, colorFilter = invFilter(ch.invert),
                                                    modifier = Modifier.fillMaxSize(), contentScale = ContentScale.Fit, alignment = Alignment.Center
                                                )
                                            }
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
                                                if (qi != tgt && (x1 < hs.value - vwE || x0 > hs.value + 2 * vwE)) continue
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
                                            .onPreviewKeyEvent { ev ->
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
                                            .horizontalScroll(hs)
                                    ) {
                                        Box(Modifier.padding(start = 8.dp).width((span * DPM).dp).fillMaxHeight()) {
                                            if (nowX > 0.dp) {
                                                Box(Modifier.offset(x = nowX).width(2.dp).fillMaxHeight().background(G_GOLD))
                                            }
                                            if (progs.isEmpty()) {
                                                GBlock(
                                                    null, ((nowSlot - winStart) / 60000f * DPM).dp, (guideMin * DPM).dp, nowMs, rr, "",
                                                    { sel = Pair(ch, null); mids[0] = -1f; mids[1] = -1f; mids[2] = 0f }, { play(ch) }, { onEdit(ch) }
                                                )
                                            }
                                            for ((pi, p) in progs.withIndex()) {
                                                val s = if (pi == 0 && p.start <= nowMs) winStart else maxOf(p.start, winStart)
                                                val e = minOf(p.stop, winEnd)
                                                val x = ((s - winStart) / 60000f * DPM).dp
                                                val nx = progs.getOrNull(pi + 1)?.start
                                                val room = if (nx != null) ((maxOf(nx, s) - s) / 60000f * DPM).dp else 10000.dp
                                                val w = ((e - s) / 60000f * DPM).dp.coerceAtLeast(minOf(24.dp, room))
                                                val live = p.start <= nowMs && nowMs < p.stop
                                                val useReq = pi == tgt
                                                val xPx = with(density) { x.toPx().toInt() }
                                                val ePx = with(density) { (x + w).toPx().toInt() }
                                                if (!useReq && (ePx < loPx || xPx > hiPx)) continue
                                                val mk = recs.firstOrNull {
                                                    it.chId == ch.id && it.start == p.start &&
                                                        (it.state == "scheduled" || it.state == "recording")
                                                }?.let { if (it.kind == "rec") "●" else "⏰" } ?: (if (Catchup.can(ch, p, nowMs)) "R" else "")
                                                GBlock(
                                                    p, x, w, nowMs, if (useReq) rr else preqs[pi], mk,
                                                    {
                                                        sel = Pair(ch, p)
                                                        mids[0] = (xPx + ePx) / 2f
                                                        mids[2] = if (live) 1f else 0f
                                                        mids[1] = -1f
                                                        val vs = hs.value
                                                        if (xPx < vs || xPx > vs + (vw * 0.7f).toInt() || ePx < vs + 80) {
                                                            scope.launch { hs.animateScrollTo((xPx - vw / 5).coerceAtLeast(0)) }
                                                        }
                                                    },
                                                    {
                                                        if (p.start > nowMs) {
                                                            dvrFor = Pair(ch, p)
                                                        } else if (Catchup.can(ch, p, nowMs)) {
                                                            GuideState.cat = cat
                                                            onCatchup(ch, p)
                                                        } else play(ch)
                                                    },
                                                    { PicFind.forMenu = p.title; onEdit(ch) }
                                                )
                                            }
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
    }
    val tt = toast
    if (tt != null) {
        androidx.compose.ui.window.Popup(
            alignment = Alignment.TopCenter,
            offset = androidx.compose.ui.unit.IntOffset(0, with(density) { 120.dp.roundToPx() })
        ) {
            Column(
                Modifier.clip(RoundedCornerShape(6.dp)).background(Color(0xE6262626)).padding(horizontal = 28.dp, vertical = 16.dp)
            ) {
                Text(tt.first, color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.Medium)
                Text(tt.second, color = Color.White, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 4.dp))
            }
        }
    }
    val d = dvrFor
    if (d != null) {
        DvrMenu(
            d.first, d.second, recs, remOn, nowMs, onDvr,
            onWatch = { dvrFor = null; play(d.first) }, onClose = { dvrFor = null },
            onDone = { msg -> toast = Pair(msg, d.second.title) }
        )
    }
}

private fun Modifier.below(dy: Dp, x: Dp = 0.dp): Modifier = this.layout { m, c ->
    val pl = m.measure(c.copy(minWidth = 0, minHeight = 0, maxHeight = androidx.compose.ui.unit.Constraints.Infinity))
    layout(pl.width, 0) { pl.place(x.roundToPx(), dy.roundToPx()) }
}

@Composable
fun ProgTimeline(start: Long, stop: Long, nowMs: Long, canTs: Boolean, tsPos: Long, noTsMsg: Boolean = false, modifier: Modifier = Modifier) {
    val len = (stop - start).coerceAtLeast(1L).toFloat()
    val fLive = ((nowMs - start) / len).coerceIn(0f, 1f)
    val fPos = if (tsPos > 0L) ((tsPos - start) / len).coerceIn(0f, 1f) else fLive
    val behind = tsPos > 0L
    BoxWithConstraints(modifier.fillMaxWidth().padding(top = if (bigTileOn) 6.dp else 8.dp, bottom = if (bigTileOn) 29.dp else 19.dp).height(5.dp)) {
        val w = maxWidth
        val sh = RoundedCornerShape(2.dp)
        Box(Modifier.fillMaxSize().clip(sh).background(Color(0x33FFFFFF)))
        if (behind) Box(Modifier.width(w * fLive).fillMaxHeight().clip(sh).background(Th.text.copy(alpha = 0.35f)))
        Box(Modifier.width(w * fPos).fillMaxHeight().clip(sh).background(Th.sel))
        if (behind) {
            Box(Modifier.align(Alignment.CenterStart).offset(x = w * fLive - 1.5.dp).requiredSize(3.dp, 13.dp).background(Color(0xFFE5484D)))
            Box(Modifier.align(Alignment.CenterStart).offset(x = w * fPos - 6.5.dp).requiredSize(13.dp).clip(CircleShape).background(Color.White))
        }
        Text(hm(start), color = M_GRAY, fontSize = 11.sp, modifier = Modifier.align(Alignment.TopStart).below(7.dp))
        Text(hm(stop), color = M_GRAY, fontSize = 11.sp, modifier = Modifier.align(Alignment.TopEnd).below(7.dp))
        if (canTs) {
            val bm = ((nowMs - tsPos) / 60000L).coerceAtLeast(0L)
            val lab = if (behind) "−$bm min" else "● LIVE"
            val f = if (behind) fPos else fLive
            Text(
                lab, color = if (behind) Th.text else Color(0xFFE5484D), fontSize = 11.sp, fontWeight = FontWeight.Bold, maxLines = 1, softWrap = false,
                modifier = Modifier.align(Alignment.TopStart).below(7.dp, x = (w * f - 22.dp).coerceIn(40.dp, (w - 90.dp).coerceAtLeast(40.dp)))
            )
        } else if (noTsMsg) {
            Text(
                "Time-shift not available on this channel", color = Th.text.copy(alpha = 0.85f), fontSize = 9.sp, fontWeight = FontWeight.Medium, maxLines = 1, softWrap = false,
                modifier = Modifier.align(Alignment.TopCenter).below(4.dp)
            )
        }
    }
}
