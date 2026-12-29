package com.example.iptvtv

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

// Liste des chaînes « La roue » : un grand cadran à gauche, les logos tournent, la chaîne choisie est la plus grande, face au titre.
// Gauche : une seconde roue, plus petite, sort à l'intérieur (catégories). Les touches et la mémoire sont celles de « La page » (Page.kt).

private val W_CX = (-280).dp         // centre du cadran, hors de l'écran
private val W_R = 509.dp             // bord gradué
private val W_LOGO = 429.dp          // rayon des logos
private val W_IN = 318.dp            // bord de la roue des catégories
private val W_SHIFT = 170.dp         // décalage quand les catégories sont sorties
private val W_LW = 108.dp
private val W_LH = 46.dp
private val W_CW = 176.dp            // largeur d'un nom de catégorie
private const val W_STEP = 8.4f      // degrés entre deux chaînes
private const val W_CSTEP = 9.5f     // degrés entre deux catégories
private const val W_TICKS = 14       // traits du cadran par chaîne
private const val W_HALF = 6         // chaînes préparées de chaque côté
private const val W_CHALF = 4

// La roue tourne sans fin seulement si aucune ligne ne se verrait deux fois.
internal fun wheelLoops(n: Int, half: Int): Boolean = n > 2 * half

// Nouvelle position de la roue (compte sans fin : elle ne revient jamais en arrière au passage de la dernière à la première).
internal fun wheelTo(at: Int, sel: Int, n: Int, loops: Boolean): Int {
    if (n <= 0) return 0
    if (!loops) return sel.coerceIn(0, n - 1)
    var d = Math.floorMod(sel - at, n)
    if (d > n / 2) d -= n
    return at + d
}

// Ligne affichée à cette place, ou -1 (petite liste : rien au-delà des deux bouts).
internal fun wheelItem(at: Int, n: Int, loops: Boolean): Int = if (n <= 0) -1 else if (loops) Math.floorMod(at, n) else if (at in 0 until n) at else -1

private class WheelPos(start: Int) {
    var to = start
    val a = Animatable(start.toFloat())
}

// Le ressort garde son élan : touche maintenue, la roue file, puis ralentit et s'arrête sur une chaîne.
@Composable
private fun rememberWheel(key: Any?, sel: Int, n: Int, loops: Boolean): WheelPos {
    val w = remember(key, n) { WheelPos(sel.coerceAtLeast(0)) }
    LaunchedEffect(w, sel) {
        if (sel < 0) return@LaunchedEffect
        w.to = wheelTo(w.to, sel, n, loops)
        w.a.animateTo(w.to.toFloat(), spring(dampingRatio = 0.80f, stiffness = 420f))
    }
    return w
}

private fun rad(deg: Float): Float = deg * (Math.PI.toFloat() / 180f)

private fun DrawScope.arc(cx: Float, r: Float, from: Float, to: Float, c: Color, w: Float) =
    drawArc(c, from, to - from, false, Offset(cx - r, size.height / 2 - r), Size(2 * r, 2 * r), style = Stroke(w, cap = StrokeCap.Round))

// Bord d'une roue ; Caravage : tracé à la main.
private fun DrawScope.rim(cx: Float, r: Float, c: Color) {
    if (!Th.atelier) { drawCircle(c, r, Offset(cx, size.height / 2), style = Stroke(1.dp.toPx())); return }
    val p = Path()
    for (i in -40..40) {
        val g = rad(i.toFloat())
        val rr = r + (sin(i * 0.31f) + 0.6f * sin(i * 0.83f + 1f)) * 0.7.dp.toPx()
        val x = cx + rr * cos(g); val y = size.height / 2 + rr * sin(g)
        if (i == -40) p.moveTo(x, y) else p.lineTo(x, y)
    }
    drawPath(p, c, style = Stroke(1.4.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
}

@Composable
internal fun ChannelWheel(
    list: List<Channel>, selIdx: Int, currentId: Int, epg: Epg, nowMs: Long, zone: Int,
    chips: List<String>, chipIdx: Int, cat: String, country: String,
    ch: Channel?, shownP: Prog?, num: Int, still: Boolean,
    ups: List<Prog>, upIdx: Int, us: LazyListState, recs: List<Rec>
) {
    val n = list.size
    val loops = wheelLoops(n, W_HALF)
    val listKey = cat + "|" + country
    val w = rememberWheel(listKey, selIdx, n, loops)
    val cLoops = wheelLoops(chips.size, W_CHALF)
    val cw = rememberWheel(chips, chipIdx, chips.size, cLoops)
    // Ouverture : la roue arrive en tournant.
    val open = remember { Animatable(0f) }
    LaunchedEffect(Unit) { open.animateTo(1f, tween(420, easing = FastOutSlowInEasing)) }
    // 0 : roue des chaînes seule ; 1 : la roue des catégories est sortie.
    val m = animateFloatAsState(if (zone == 2) 1f else 0f, tween(300, easing = FastOutSlowInEasing), label = "wheelCats")
    // Autre catégorie : les nouvelles chaînes apparaissent en douceur (rien à l'ouverture).
    val opened = remember { booleanArrayOf(false) }
    val fade = remember(listKey) { Animatable(if (opened[0]) 0f else 1f) }
    LaunchedEffect(fade) { opened[0] = true; fade.animateTo(1f, tween(220)) }

    val base = if (Th.deep) Th.veil else Th.bgBottom
    val bar = Th.bar
    val ink = Th.text
    val nowP = list.getOrNull(selIdx)?.let { epg.now(it.epgId) }
    val frac = animateFloatAsState(nowP?.let { fracOf(it, nowMs) } ?: 0f, tween(200), label = "wheelBar")
    fun roll() = (1f - open.value) * -22f
    BoxWithConstraints(Modifier.fillMaxSize().drawBehind {
        val k = m.value
        drawRect(Brush.horizontalGradient(
            0f to base.copy(alpha = 0.97f), 0.30f + 0.15f * k to base.copy(alpha = 0.94f),
            0.56f + 0.12f * k to base.copy(alpha = 0.66f), 0.82f + 0.08f * k to base.copy(alpha = 0f), 1f to base.copy(alpha = 0f)
        ))
    }) {
        val full = maxHeight
        // ----- Les deux bords, les graduations et l'avancement du programme choisi -----
        Canvas(Modifier.fillMaxSize()) {
            val k = m.value
            val cx = W_CX.toPx() + W_SHIFT.toPx() * k - 200.dp.toPx() * (1f - open.value)
            val cy = size.height / 2
            val r = W_R.toPx()
            rim(cx, r, ink.copy(alpha = 0.24f))
            val gap = W_STEP / W_TICKS
            val pos = w.a.value * W_TICKS - roll() / gap       // trait en face du milieu
            val mid = pos.roundToInt()
            for (i in mid - 58..mid + 58) {
                val g = (i - pos) * gap
                val big = Math.floorMod(i, W_TICKS) == 0
                val a = 0.6f * (1f - abs(g) / 36f)
                if (a <= 0f) continue
                val co = cos(rad(g)); val si = sin(rad(g))
                val r2 = r + (if (big) 9.dp else 4.dp).toPx()
                drawLine(ink.copy(alpha = a), Offset(cx + r * co, cy + r * si), Offset(cx + r2 * co, cy + r2 * si), 1.dp.toPx())
            }
            if (nowP != null) {
                arc(cx, r, -3.6f, 3.6f, Color(0xFF6D7176), 3.5.dp.toPx())
                arc(cx, r, -3.6f, -3.6f + 7.2f * frac.value.coerceAtLeast(0.03f), bar, 4.5.dp.toPx())
            }
            if (k > 0.01f) {
                val ri = W_IN.toPx()
                rim(cx, ri, ink.copy(alpha = 0.36f * k))
                arc(cx, ri, -4f, 4f, ink.copy(alpha = k), 4.dp.toPx())
            }
        }
        // ----- Chaînes -----
        val mid by remember(w) { derivedStateOf { w.a.value.roundToInt() } }
        for (j in mid - W_HALF..mid + W_HALF) {
            val i = wheelItem(j, n, loops)
            val c = list.getOrNull(i) ?: continue
            key(listKey, j) {
                Box(
                    Modifier.size(W_LW, W_LH).graphicsLayer {
                        val d = j - w.a.value
                        val ad = abs(d)
                        val near = (1f - ad).coerceIn(0f, 1f)
                        val g = d * W_STEP + roll() + (1f - fade.value) * 5f
                        val cx = W_CX.toPx() + W_SHIFT.toPx() * m.value - 200.dp.toPx() * (1f - open.value)
                        translationX = cx + W_LOGO.toPx() * cos(rad(g)) - size.width / 2
                        translationY = full.toPx() / 2 + W_LOGO.toPx() * sin(rad(g)) - size.height / 2
                        rotationZ = g
                        val s = 0.70f + 0.30f * near - 0.025f * (ad - 1f).coerceAtLeast(0f)
                        scaleX = s; scaleY = s
                        alpha = ((if (near > 0f) 0.78f + 0.22f * near else 0.78f - (ad - 1f) * 0.14f).coerceIn(0f, 1f)) * fade.value * (1f - 0.15f * m.value)
                    },
                    contentAlignment = Alignment.Center
                ) {
                    if (c.icon.isNotBlank()) EvenLogo(c.icon, c.invert, W_LW, W_LH, ax = 0.5f, ay = 0.5f)
                    else Text(
                        niceName(c.name), color = ink, fontSize = 17.sp, lineHeight = 20.sp, fontWeight = FontWeight.Bold,
                        maxLines = 2, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center
                    )
                    // Chaîne en cours de lecture : petit point à gauche.
                    if (c.id == currentId) Box(Modifier.align(Alignment.CenterStart).offset(x = (-12).dp).size(6.dp).clip(Round).background(Th.sel))
                }
            }
        }
        // ----- Catégories, sur la petite roue -----
        val catsOut by remember { derivedStateOf { m.value > 0.01f } }
        if (catsOut) {
            val cm by remember(cw) { derivedStateOf { cw.a.value.roundToInt() } }
            for (j in cm - W_CHALF..cm + W_CHALF) {
                val i = wheelItem(j, chips.size, cLoops)
                val c = chips.getOrNull(i) ?: continue
                key(j) {
                    Row(
                        Modifier.size(W_CW, 44.dp).graphicsLayer {
                            val d = j - cw.a.value
                            val ad = abs(d)
                            val near = (1f - ad).coerceIn(0f, 1f)
                            val g = d * W_CSTEP
                            val cx = W_CX.toPx() + W_SHIFT.toPx() * m.value
                            val r = (W_IN - 14.dp).toPx()
                            // Le nom finit contre le bord : il tourne autour de sa fin.
                            transformOrigin = androidx.compose.ui.graphics.TransformOrigin(1f, 0.5f)
                            translationX = cx + r * cos(rad(g)) - size.width
                            translationY = full.toPx() / 2 + r * sin(rad(g)) - size.height / 2
                            rotationZ = g
                            val s = 0.78f + 0.22f * near
                            scaleX = s; scaleY = s
                            alpha = ((if (near > 0f) 0.68f + 0.32f * near else 0.68f - (ad - 1f) * 0.16f).coerceIn(0f, 1f)) * m.value
                        },
                        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.End
                    ) {
                        val locked = isLocked(c)
                        if (c == "#co") { GlobeIcon(ink, Modifier.size(17.dp)); Spacer(Modifier.width(8.dp)) }
                        if (locked) { LockIcon(ink, Modifier.size(15.dp)); Spacer(Modifier.width(8.dp)) }
                        Text(
                            if (c == "#co") countryLabel(country) else if (locked) c.drop(1) else if (c.isEmpty()) tr("All channels") else catName(c),
                            color = ink, fontSize = 19.sp, lineHeight = 21.sp, fontWeight = if (i == chipIdx) FontWeight.Bold else FontWeight.Medium,
                            maxLines = if (i == chipIdx) 2 else 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.End, modifier = Modifier.weight(1f, fill = false)
                        )
                    }
                }
            }
        }
        // ----- Titre du programme, en face de la chaîne choisie -----
        if (ch != null) {
            val ta = remember(ch.id, shownP?.start) { Animatable(0f) }
            LaunchedEffect(ta) { ta.animateTo(1f, tween(180)) }
            // La roue file : le titre s'efface, il revient quand elle s'arrête.
            val calm = animateFloatAsState(if (still) 1f else 0f, tween(if (still) 160 else 90), label = "wheelTitle")
            var lines by remember(ch.id, shownP?.start) { mutableStateOf(1) }
            Column(
                Modifier.padding(top = if (lines > 1) full / 2 - 56.dp else full / 2 - 40.dp).width(370.dp).graphicsLayer {
                    translationX = (W_CX + W_R + 36.dp).toPx() + W_SHIFT.toPx() * m.value - 8.dp.toPx() * (1f - ta.value)
                    alpha = ta.value * calm.value * open.value
                }
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        (if (zone == 2) "" else (if (cat.isEmpty()) tr("All channels") else catName(cat)) + "  ·  ") + (if (num > 0) "$num  " else "") + niceName(ch.name),
                        color = Th.sub, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false)
                    )
                    if (ch.arch > 0) ReplayIcon(Th.sel, 12.dp, Modifier.padding(start = 8.dp))
                    if (ch.id == currentId && upIdx < 0) { Spacer(Modifier.width(10.dp)); EqBars() }
                }
                Text(
                    shownP?.title?.ifBlank { null } ?: tr("No guide information"), color = if (shownP != null) ink else Th.sub, fontSize = 28.sp, lineHeight = 33.sp,
                    fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis, onTextLayout = { lines = it.lineCount },
                    modifier = Modifier.padding(top = 2.dp)
                )
                if (shownP != null) Text(
                    (if (shownP.start > nowMs) dayLabel(shownP.start, nowMs) + "  ·  " else "") + "${hm(shownP.start)} – ${hm(shownP.stop)}" +
                        (if (shownP.start <= nowMs) "   +" + barDur(shownP.stop - nowMs) else ""),
                    color = Th.time, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, softWrap = false, modifier = Modifier.padding(top = 4.dp)
                )
                if (zone == 1) LazyColumn(state = us, userScrollEnabled = false, modifier = Modifier.padding(top = 14.dp).fillMaxWidth().height(26.dp * P_UPS)) {
                    itemsIndexed(ups) { i, p -> UpLine(ch, p, i == upIdx, recs, nowMs) }
                }
                else ups.firstOrNull()?.let { p ->
                    Row(Modifier.padding(top = 14.dp)) {
                        Text(hm(p.start), color = Th.time, fontSize = 14.sp, fontWeight = FontWeight.Bold, maxLines = 1, softWrap = false)
                        Text(p.title, color = Th.sub, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(start = 12.dp))
                    }
                }
            }
        }
    }
}
