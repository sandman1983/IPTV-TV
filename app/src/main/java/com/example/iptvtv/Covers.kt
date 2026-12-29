package com.example.iptvtv

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.sign

// Liste des chaînes « Les pochettes » : petites images debout sur un sol noir brillant, celle du milieu de face, les autres de biais.
// Haut : elles se retournent une à une, au dos la soirée de la chaîne. Les touches et la mémoire sont celles des cartes horizontales (Strip.kt).
// Les images du guide sont petites : la plus grande garde la taille de « La page » (224 dp), jamais plus.

private val C_W = 224.dp
private val C_H = 126.dp
private val C_REF = 50.dp            // hauteur du reflet
private val C_LW = 132.dp            // place d'un logo, au-dessus de l'image
private val C_LH = 40.dp
private const val C_HALF = 6         // pochettes préparées de chaque côté
private const val C_TILT = 50f

// La rangée tourne sans fin seulement si aucune pochette ne se verrait deux fois.
internal fun coverLoops(n: Int, half: Int = C_HALF): Boolean = n > 2 * half

// Nouvelle position (compte sans fin : elle ne revient pas en arrière en passant de la dernière à la première).
internal fun coverTo(at: Int, sel: Int, n: Int, loops: Boolean): Int {
    if (n <= 0) return 0
    if (!loops) return sel.coerceIn(0, n - 1)
    var d = Math.floorMod(sel - at, n)
    if (d > n / 2) d -= n
    return at + d
}

// Pochette à cette place, ou -1 (petite liste : rien au-delà des deux bouts).
internal fun coverItem(at: Int, n: Int, loops: Boolean): Int = if (n <= 0) -1 else if (loops) Math.floorMod(at, n) else if (at in 0 until n) at else -1

// Retournement : f va de 0 (chaînes) à 1 (soirée), les pochettes du milieu partent les premières. Angle de la face, 90 = cachée.
internal fun coverFlip(f: Float, away: Int, back: Boolean): Float {
    val u = ((f * 0.82f - away * 0.05f) / 0.52f).coerceIn(0f, 1f) * 2f
    return if (!back) { if (u >= 1f) 90f else -90f * u * u } else { if (u <= 1f) 90f else (2f - u).let { 90f * it * it } }
}

private fun mix(a: Float, b: Float, k: Float) = a + (b - a) * k
private fun smooth(x: Float): Float { val k = x.coerceIn(0f, 1f); return k * k * (3 - 2 * k) }

private class CoverPos(start: Int) {
    var to = start
    val a = Animatable(start.toFloat())
}

// Le ressort garde son élan : touche maintenue, les pochettes filent, puis la dernière se tourne vers nous.
@Composable
private fun rememberCovers(key: Any?, sel: Int, n: Int, loops: Boolean): CoverPos {
    val w = remember(key, n) { CoverPos(sel.coerceAtLeast(0)) }
    LaunchedEffect(w, sel) {
        if (sel < 0) return@LaunchedEffect
        w.to = coverTo(w.to, sel, n, loops)
        w.a.animateTo(w.to.toFloat(), spring(dampingRatio = 0.92f, stiffness = 300f))
    }
    return w
}

@Composable
internal fun ChannelCovers(
    list: List<Channel>, selIdx: Int, currentId: Int, epg: Epg, nowMs: Long,
    ch: Channel?, prog: Prog?, still: Boolean, evening: ProgLine?, eveningOn: Boolean,
    chips: List<String>, chipIdx: Int, inCats: Boolean, cat: String, country: String, cs: LazyListState,
    recs: List<Rec>
) {
    val n = list.size
    val loops = coverLoops(n)
    val listKey = "$cat|$country"
    val pos = rememberCovers(listKey, selIdx, n, loops)
    // Ouverture : elles montent du sol, du milieu vers les bords.
    val open = remember { Animatable(0f) }
    LaunchedEffect(Unit) { open.animateTo(1f, tween(620, easing = LinearEasing)) }
    // Autre catégorie : le paquet se referme pendant la petite attente, puis s'ouvre sur les nouvelles chaînes.
    val chip = chips.getOrNull(chipIdx)
    val closing = inCats && chip != null && chip != "#co" && !isLocked(chip) && chip != cat
    val spread = remember { Animatable(0f) }
    val seenKey = remember { arrayOf(listKey) }
    LaunchedEffect(closing, listKey) {
        if (seenKey[0] != listKey) { seenKey[0] = listKey; spread.snapTo(0f) }
        if (closing) spread.animateTo(0f, tween(220, easing = FastOutSlowInEasing))
        else { if (open.value >= 1f && spread.value > 0.99f) return@LaunchedEffect; spread.animateTo(1f, tween(480, easing = FastOutSlowInEasing)) }
    }
    // 0 : les chaînes ; 1 : retournées, la soirée.
    val flip = animateFloatAsState(if (eveningOn) 1f else 0f, tween(780, easing = LinearEasing), label = "coverFlip")
    val turn = remember { intArrayOf(0) }
    val was = remember { booleanArrayOf(false) }
    if (eveningOn && !was[0]) turn[0]++
    was[0] = eveningOn
    val evN = evening?.progs?.size ?: 0
    val evPos = rememberCovers(Triple(evening?.ch?.id, evening?.progs?.firstOrNull()?.start, turn[0]), if (evening != null) evening.idx else -1, evN, false)
    val frontOn by remember { derivedStateOf { flip.value < 1f } }
    val backOn by remember { derivedStateOf { flip.value > 0f } }
    val frameA = animateFloatAsState(if (inCats) 0f else 1f, tween(180), label = "coverFrame")

    val base = if (Th.deep) Th.veil else Th.bgBottom
    BoxWithConstraints(Modifier.fillMaxSize().drawBehind {
        drawRect(Brush.verticalGradient(
            0f to base.copy(alpha = 0.05f), 0.24f to base.copy(alpha = 0.12f), 0.44f to base.copy(alpha = 0.62f),
            0.62f to base.copy(alpha = 0.94f), 0.74f to base.copy(alpha = 1f), 1f to base.copy(alpha = 1f)
        ))
    }) {
        val top = maxHeight / 2
        val mid = maxWidth / 2
        if (frontOn) CoverRow(
            pos, n, loops, top, mid, base, listKey, { spread.value }, { open.value }, { k -> coverFlip(flip.value, k, false) }, { frameA.value },
            pic = { i -> list.getOrNull(i)?.let { c ->
                CoverPic(c, epg.now(c.epgId))
                if (c.id in RecNow.ids) RecTag(Modifier.align(Alignment.TopEnd).padding(6.dp))
            } },
            label = { i -> list.getOrNull(i)?.let { c ->
                if (c.icon.isNotBlank()) EvenLogo(c.icon, c.invert, C_LW, C_LH, ax = 0.5f, ay = 0.5f)
                else CoverText(niceName(c.name))
            } }
        )
        if (backOn && evening != null) {
            val today = dayLabel(nowMs, nowMs)
            CoverRow(
                evPos, evN, false, top, mid, base, turn[0], { 1f }, { 1f }, { k -> coverFlip(flip.value, k, true) }, { 1f },
                pic = { i -> evening.progs.getOrNull(i)?.let { CoverPic(evening.ch, it) } },
                label = { i -> evening.progs.getOrNull(i)?.let { p ->
                    val day = dayLabel(p.start, nowMs)
                    val id = "${evening.ch.id}_${p.start}"
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        // Autre jour : jour court devant l'heure, la date complète est écrite sous l'image.
                        CoverText(
                            if (p.start <= nowMs) tr("Now")
                            else (if (day != today) java.text.SimpleDateFormat("EEE", Lang.loc).format(java.util.Date(p.start)) + " " else "") + hm(p.start)
                        )
                        if (recs.any { it.id == id + "_rec" && (it.state == "scheduled" || it.state == "recording") }) RecMark(evening.ch.id, p, Modifier.padding(start = 6.dp), onLight = false)
                        if (recs.any { it.id == id + "_rem" && it.state == "scheduled" }) UpMark(Th.sel, Modifier.padding(start = 6.dp))
                    }
                } }
            )
        }
        // ----- Titre, sous la pochette de face -----
        if (ch != null) {
            val ta = remember(ch.id, prog?.start, eveningOn) { Animatable(0f) }
            LaunchedEffect(ta) { ta.animateTo(1f, tween(200, delayMillis = 60)) }
            val calm = animateFloatAsState(if (still && !closing) 1f else 0f, tween(if (still && !closing) 160 else 90), label = "coverTitle")
            Column(
                Modifier.align(Alignment.TopCenter).padding(top = top + C_H + 20.dp).width(720.dp).graphicsLayer { alpha = ta.value * calm.value * open.value },
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text(
                    prog?.title?.ifBlank { null } ?: tr("No guide information"), color = if (prog != null) Th.text else Th.sub, fontSize = 26.sp, lineHeight = 31.sp,
                    fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center
                )
                Row(Modifier.padding(top = 3.dp).height(20.dp), verticalAlignment = Alignment.CenterVertically) {
                    val coming = prog != null && prog.start > nowMs
                    // Au dos (ou sans logo pour le dire) : le nom de la chaîne.
                    if (eveningOn) Text(niceName(ch.name) + "  ·  ", color = Th.text, fontSize = 14.sp, fontWeight = FontWeight.Bold, maxLines = 1, softWrap = false)
                    if (prog != null) {
                        Text(
                            (if (coming) dayLabel(prog.start, nowMs) + "  ·  " else "") + "${hm(prog.start)} – ${hm(prog.stop)}",
                            color = Th.time, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, softWrap = false
                        )
                        if (!coming) {
                            Bar(fracOf(prog, nowMs), Modifier.width(144.dp).padding(horizontal = 12.dp), 4.dp)
                            Text("+" + barDur(prog.stop - nowMs), color = Th.sub, fontSize = 14.sp, maxLines = 1, softWrap = false)
                        }
                    }
                    if (ch.arch > 0) ReplayIcon(Th.sel, 12.dp, Modifier.padding(start = 10.dp))
                    if (ch.id == currentId && !coming) { Spacer(Modifier.width(10.dp)); EqBars() }
                }
            }
        }
        CoverCats(chips, chipIdx, inCats, cat, country, cs, Modifier.align(Alignment.BottomCenter).padding(bottom = 14.dp).graphicsLayer { alpha = open.value * (1f - 0.65f * flip.value) })
    }
}

@Composable
private fun CoverText(t: String) = Text(
    t, color = Th.text, fontSize = 20.sp, lineHeight = 21.sp, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center
)

@Composable
private fun CoverPic(c: Channel, p: Prog?) {
    val pic = p?.icon.orEmpty()
    val ctx = LocalContext.current
    val alt: @Composable () -> Unit = { ArtBg(logo = c.icon, cat = p?.cat.orEmpty(), title = p?.title.orEmpty()) }
    if (pic.isBlank()) alt()
    else {
        val req = remember(pic) {
            coil.request.ImageRequest.Builder(ctx).data(pic).size(448, 252).precision(coil.size.Precision.INEXACT).crossfade(120).build()
        }
        ProgPic(req, Modifier.fillMaxSize()) { alt() }
    }
}

// Une rangée de pochettes. Tout ce qui bouge est lu au dessin : rien n'est recomposé pendant la glissade, sauf au passage d'une pochette.
@Composable
private fun BoxScope.CoverRow(
    pos: CoverPos, n: Int, loops: Boolean, top: Dp, midX: Dp, floor: Color, rowKey: Any,
    spread: () -> Float, open: () -> Float, turned: (Int) -> Float, frame: () -> Float,
    pic: @Composable BoxScope.(Int) -> Unit, label: @Composable (Int) -> Unit
) {
    val mid by remember(pos) { derivedStateOf { pos.a.value.roundToInt() } }
    val m = mid
    for (j in m - C_HALF..m + C_HALF) {
        val i = coverItem(j, n, loops)
        if (i < 0) continue
        val away = abs(j - m)
        key(rowKey, j) {
            val sh = RoundedCornerShape(6.dp, i)
            Box(
                Modifier.zIndex(20f - away).size(C_W, C_H + C_REF).graphicsLayer {
                    val d = j - pos.a.value
                    val a = abs(d)
                    val dd = d * mix(0.12f, 1f, spread())
                    val u = smooth(abs(dd))
                    val far = (abs(dd) - 1f).coerceAtLeast(0f)
                    val pr = 1000f / (1000f + u * 190f + far * 10f)
                    val up = 1f - ((open() * 0.85f - a * 0.05f) / 0.5f).coerceIn(0f, 1f)
                    val f = turned(away)
                    transformOrigin = TransformOrigin(0.5f, (C_H / 2) / (C_H + C_REF))
                    translationX = midX.toPx() + sign(dd) * (u * 220.dp.toPx() + far * 131.dp.toPx()) * pr - size.width / 2
                    translationY = top.toPx() + up * up * up * 120.dp.toPx()
                    scaleX = pr; scaleY = pr
                    // Le biais s'efface pendant le retournement : l'image n'apparaît jamais à l'envers.
                    rotationY = -sign(dd) * u * C_TILT * (1f - abs(f) / 90f) + f
                    cameraDistance = 7.6f * density
                    alpha = if (abs(f) >= 90f) 0f else (1f - (a - 4f).coerceAtLeast(0f) * 0.62f).coerceIn(0f, 1f) * ((1f - up) * 2f).coerceIn(0f, 1f)
                }.drawWithContent {
                    // Reflet : la même image à l'envers, qui se perd dans le sol.
                    val h = C_H.toPx()
                    val gap = 2.5.dp.toPx()
                    clipRect(0f, h + gap, size.width, size.height) {
                        withTransform({ translate(0f, 2 * h + gap); scale(1f, -1f, Offset.Zero) }) { this@drawWithContent.drawContent() }
                        drawRect(
                            Brush.verticalGradient(0f to floor.copy(alpha = 0.62f), 1f to floor.copy(alpha = 1f), startY = h + gap, endY = size.height),
                            Offset(0f, h + gap), Size(size.width, size.height - h - gap)
                        )
                    }
                    drawContent()
                }
            ) {
                Box(Modifier.size(C_W, C_H).clip(sh).background(Th.cardBg)) {
                    pic(i)
                    // Plus loin du milieu : plus sombre.
                    Box(Modifier.matchParentSize().graphicsLayer {
                        val a = abs(j - pos.a.value)
                        alpha = smooth(a) * (0.42f + 0.05f * a.coerceAtMost(4f))
                    }.background(Color.Black))
                }
                Box(Modifier.size(C_W, C_H).graphicsLayer { alpha = (1f - smooth(abs(j - pos.a.value))) * frame() }.glassFrame(sh, 1f, 2.5.dp))
            }
            // Logo (ou heure) au-dessus, toujours droit, rien derrière.
            Box(
                Modifier.zIndex(40f - away).size(C_LW, C_LH).graphicsLayer {
                    val d = j - pos.a.value
                    val a = abs(d)
                    val near = 1f - smooth(a)
                    val far = (a - 1f).coerceAtLeast(0f)
                    val u = smooth(a)
                    val pr = 1000f / (1000f + u * 190f + far * 10f)
                    val up = 1f - ((open() * 0.85f - a * 0.05f) / 0.5f).coerceIn(0f, 1f)
                    translationX = midX.toPx() + sign(d) * (u * 220.dp.toPx() + far * 131.dp.toPx()) * pr - size.width / 2
                    translationY = (top - 8.dp - 17.dp * near).toPx() - size.height / 2 + up * up * up * 120.dp.toPx()
                    val s = 0.70f + 0.30f * near
                    scaleX = s; scaleY = s
                    alpha = (0.74f + 0.26f * near) * (1f - (a - 4f).coerceAtLeast(0f) * 0.62f).coerceIn(0f, 1f) *
                        ((spread() - 0.75f) * 4f).coerceIn(0f, 1f) * ((1f - up) * 2f - 1f).coerceIn(0f, 1f) *
                        (if (abs(turned(away)) < 45f) 1f else 0f) * (if (a in 0.4f..0.75f) 0.2f else 1f)
                },
                contentAlignment = Alignment.Center
            ) { label(i) }
        }
    }
}

// Catégories, en simple texte sous les pochettes ; la catégorie ouverte est soulignée, plus fort quand on est dessus.
@Composable
private fun CoverCats(chips: List<String>, at: Int, active: Boolean, cat: String, country: String, cs: LazyListState, modifier: Modifier) {
    // À l'ouverture, la catégorie ouverte est visible.
    LaunchedEffect(Unit) { cs.scrollToItem((chips.indexOf(cat) - 2).coerceAtLeast(0)) }
    LazyRow(
        state = cs, userScrollEnabled = false,
        horizontalArrangement = Arrangement.spacedBy(26.dp, Alignment.CenterHorizontally),
        contentPadding = PaddingValues(horizontal = 40.dp),
        modifier = modifier.fillMaxWidth().graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }.drawWithContent {
            drawContent()
            val e = 40.dp.toPx() / size.width
            drawRect(Brush.horizontalGradient(0f to Color.Transparent, e to Color.Black, 1f - e to Color.Black, 1f to Color.Transparent), blendMode = BlendMode.DstIn)
        }
    ) {
        itemsIndexed(chips) { i, c ->
            val on = if (active) i == at else c == cat
            val locked = isLocked(c)
            val k by animateFloatAsState(if (on) 1f else 0f, tween(140), label = "coverCat")
            val ink = Th.text
            val line = Th.sel
            Row(
                Modifier.height(28.dp).graphicsLayer { alpha = if (active) 0.78f + 0.22f * k else 0.55f + 0.45f * k }.drawBehind {
                    val h = (if (active) 3.dp else 1.5.dp).toPx()
                    if (k > 0.01f) drawRect(line, Offset(size.width * (1f - k) / 2, size.height - h), Size(size.width * k, h), alpha = if (active) 1f else 0.6f)
                },
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (c == "#co") { GlobeIcon(ink, Modifier.size(14.dp)); Spacer(Modifier.width(7.dp)) }
                if (locked) { LockIcon(ink, Modifier.size(12.dp)); Spacer(Modifier.width(7.dp)) }
                Text(
                    if (c == "#co") countryLabel(country) else if (c.isEmpty()) tr("All") else if (locked) c.drop(1) else catName(c),
                    color = ink, fontSize = 15.sp, fontWeight = if (on) FontWeight.Bold else FontWeight.Medium, maxLines = 1, softWrap = false
                )
            }
        }
    }
}
