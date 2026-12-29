package com.example.iptvtv

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.ImageShader
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathMeasure
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.layout.layout
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.offset

// Thème « Caravage » (Th.atelier) : noir chaud, lumière venue d'un coin, craie autour de ce qui est choisi, drap rouge sur les boutons.
// Tout son dessin est ici ; les autres thèmes n'entrent jamais dans ces fonctions.

// ----- Matières : petites images répétées, créées une seule fois -----
private const val TILE = 160
private object Grain {
    // Trous et grains irréguliers, comme la craie sur un papier rugueux. hole = part des trous.
    private fun rough(c: Int, seed: Int, hole: Float): Brush {
        val r = java.util.Random(seed.toLong())
        val a = FloatArray(TILE * TILE) { r.nextFloat() }
        val px = IntArray(TILE * TILE)
        for (y in 0 until TILE) for (x in 0 until TILE) {
            fun v(dx: Int, dy: Int) = a[((y + dy + TILE) % TILE) * TILE + (x + dx + TILE) % TILE]
            val n = v(0, 0) * 0.5f + (v(1, 0) + v(0, 1) + v(-1, 0) + v(0, -1)) * 0.125f
            val k = ((n - hole) / 0.16f).coerceIn(0f, 1f)
            px[y * TILE + x] = ((k * 255f).toInt() shl 24) or (c and 0xFFFFFF)
        }
        return shader(px)
    }
    private fun shader(px: IntArray): Brush {
        val b = android.graphics.Bitmap.createBitmap(px, TILE, TILE, android.graphics.Bitmap.Config.ARGB_8888)
        return ShaderBrush(ImageShader(b.asImageBitmap(), TileMode.Repeated, TileMode.Repeated))
    }
    // Une texture par couleur choisie (réglage Couleurs), gardée.
    private val made = HashMap<Int, Brush>()
    private fun of(c: Color, seed: Int, hole: Float): Brush { val k = c.toArgb() and 0xFFFFFF; return made.getOrPut(k * 8 + seed) { rough(k, seed, hole) } }
    val chalk: Brush get() = of(Th.sel, 3, 0.30f)
    val ochre: Brush get() = of(Th.bar, 5, 0.24f)
    val mask: Brush by lazy { rough(0xFFFFFF, 9, 0.20f) }
    // Papier : points clairs très discrets.
    val paper: Brush by lazy {
        val r = java.util.Random(8)
        shader(IntArray(TILE * TILE) { ((r.nextFloat() * r.nextFloat() * 22f).toInt() shl 24) or 0xFFF8EA })
    }
}

// ----- Trait à la main -----
// Points d'un cadre arrondi tracé à la main : part du haut, fait le tour et dépasse un peu son départ. inset : distance au bord
// (négatif = dehors), amp : tremblement. Toujours les mêmes points pour la même taille (le cadre ne bouge pas tout seul).
internal fun handRect(w: Float, h: Float, inset: Float, radius: Float, amp: Float, step: Float, over: Float = 0.12f): List<Pair<Float, Float>> {
    val l = inset; val t = inset; val r = w - inset; val b = h - inset
    if (r - l < 2f || b - t < 2f) return emptyList()
    val c = radius.coerceIn(0f, minOf(r - l, b - t) / 2f)
    val ex = r - l - 2 * c; val ey = b - t - 2 * c; val q = (Math.PI * c / 2).toFloat()
    val total = 2 * ex + 2 * ey + 4 * q
    // Point à la distance d sur le contour, et sa direction vers l'intérieur.
    fun at(d0: Float): FloatArray {
        var d = d0 % total; if (d < 0) d += total
        fun arc(cx: Float, cy: Float, a0: Double, k: Float): FloatArray {
            val a = a0 + k / c; val ca = Math.cos(a).toFloat(); val sa = Math.sin(a).toFloat()
            return floatArrayOf(cx + ca * c, cy + sa * c, -ca, -sa)
        }
        if (d < ex) return floatArrayOf(l + c + d, t, 0f, 1f); d -= ex
        if (d < q) return arc(r - c, t + c, -Math.PI / 2, d); d -= q
        if (d < ey) return floatArrayOf(r, t + c + d, -1f, 0f); d -= ey
        if (d < q) return arc(r - c, b - c, 0.0, d); d -= q
        if (d < ex) return floatArrayOf(r - c - d, b, 0f, -1f); d -= ex
        if (d < q) return arc(l + c, b - c, Math.PI / 2, d); d -= q
        if (d < ey) return floatArrayOf(l, b - c - d, 1f, 0f); d -= ey
        return arc(l + c, t + c, Math.PI, d.coerceAtMost(q))
    }
    val rnd = java.util.Random((w * 31 + h * 7).toLong())
    val ph = rnd.nextFloat() * 6f
    val start = ex * 0.12f
    val len = total * (1f + over * (ex / total) * 2f)
    // Points serrés dans les arrondis : trop espacés, le trait coupait les coins et le fond de la tuile dépassait derrière lui.
    val wide = maxOf(step, len / 150f)
    val tight = minOf(wide, maxOf(c * 0.3f, step * 0.12f))
    fun bend(d0: Float): Boolean {
        var d = d0 % total
        for (e in floatArrayOf(ex, ey, ex, ey)) { if (d < e) return false; d -= e; if (d < q) return true; d -= q }
        return true
    }
    val out = ArrayList<Pair<Float, Float>>()
    var d = 0f
    while (true) {
        val p = at(start + d)
        val calm = if (bend(start + d)) 0.35f else 1f
        val o = amp * (0.6f * Math.sin(ph + d / (step * 5.0)).toFloat() + (rnd.nextFloat() - 0.5f) * 0.8f) * calm
        out.add(Pair(p[0] + p[2] * o, p[1] + p[3] * o))
        if (d >= len) break
        // Un trait droit s'arrête au début de l'arrondi suivant, pour ne pas le sauter.
        var next = d + if (bend(start + d)) tight else wide
        // (Cherché pas à pas : sur une petite tuile, l'arrondi entier est plus court que ce pas.)
        if (!bend(start + d)) { var x = d + tight; while (x < next && !bend(start + x)) x += tight; next = minOf(x, next) }
        d = minOf(next, len)
    }
    return out
}

private fun List<Pair<Float, Float>>.toPath(): Path = Path().also { p ->
    if (size < 3) return@also
    p.moveTo(this[0].first, this[0].second)
    for (i in 1 until size - 1) {
        val a = this[i]; val b = this[i + 1]
        p.quadraticBezierTo(a.first, a.second, (a.first + b.first) / 2f, (a.second + b.second) / 2f)
    }
    p.lineTo(last().first, last().second)
}

private fun Shape.corner(s: Size, d: androidx.compose.ui.unit.Density): Float =
    (createOutline(s, androidx.compose.ui.unit.LayoutDirection.Ltr, d) as? Outline.Rounded)?.roundRect?.topLeftCornerRadius?.x ?: 0f

// Craie autour de l'élément choisi : elle se trace en un quart de seconde (déjà un tiers visible dès la première image).
// inset : distance au bord ; négatif = autour, dehors.
private fun Modifier.chalk(shape: Shape, g: Float, inset: Dp, width: Dp): Modifier = composed {
    val p = remember { Animatable(0.34f) }
    LaunchedEffect(Unit) { p.animateTo(1f, tween(240, easing = LinearOutSlowInEasing)) }
    val meter = remember { PathMeasure() }
    val part = remember { Path() }
    this.drawWithCache {
        val i = inset.toPx(); val sw = width.toPx()
        val r = (shape.corner(size, this) - i).coerceAtLeast(3.dp.toPx())
        val step = 11.dp.toPx()
        val hs = shape as? HandShape
        val hand = hs?.points(size, density)
        val seed = hs?.seed ?: 0
        // Le trait se referme pile sur son départ (il le dépassait : deux lignes l'une sur l'autre à la jonction).
        val main = if (hand != null) closedPath(hand.inward(i)) else handRect(size.width, size.height, i, r, 0.55.dp.toPx(), step, 0f).toPath()
        val thin = if (hand != null) closedPath(hand.inward(i + 0.4.dp.toPx()).shaky(seed, 0.6.dp.toPx())) else handRect(size.width, size.height, i + 0.6.dp.toPx(), r, 0.9.dp.toPx(), step * 1.3f, 0.3f).toPath()
        onDrawWithContent {
            drawContent()
            val full = p.value >= 0.999f
            val line = if (full) main else {
                meter.setPath(main, false); part.reset()
                meter.getSegment(0f, meter.length * p.value, part, true); part
            }
            drawPath(line, Grain.chalk, alpha = g, style = Stroke(sw, cap = StrokeCap.Round, join = StrokeJoin.Round))
            if (full) drawPath(thin, Grain.chalk, alpha = 0.6f * g, style = Stroke(sw * 0.45f, cap = StrokeCap.Round, join = StrokeJoin.Round))
        }
    }
}

// ----- Ce que le reste de l'app utilise -----

// Cadre de l'élément choisi, à la place du cadre de verre des autres thèmes.
fun Modifier.artFrame(shape: Shape, g: Float = 1f, inset: Dp = 1.35.dp, width: Dp = 2.6.dp): Modifier =
    chalk(shape, g, inset, width)

// Ligne choisie d'une liste.
fun Modifier.artRow(shape: Shape): Modifier =
    background(TILE_DARK, shape).background(Th.sel.copy(alpha = 0.06f), shape).artFrame(shape, inset = 1.dp)

// Boutons : au repos, terre d'ombre ; choisi, le drap rouge du Caravage, éclairé d'un côté (la craie en fait le tour).
// Rien dans les autres thèmes.
fun Modifier.cloth(f: Boolean, rest: Boolean = false): Modifier =
    if (!Th.atelier || (!f && !rest)) this
    else background(Brush.linearGradient(if (f) Palette.cloth.let { listOf(it.c, it.mid, it.low) } else listOf(Color(0xE63A2417), Color(0xE6170D08))))

// Second passage du crayon, à côté du premier.
private fun List<Pair<Float, Float>>.shaky(seed: Int, d: Float): List<Pair<Float, Float>> {
    val q = java.util.Random(seed * 17L + 3L); q.nextFloat()
    return map { Pair(it.first + (q.nextFloat() * 2f - 1f) * d, it.second + (q.nextFloat() * 2f - 1f) * d) }
}

// Caravage : contour au crayon des cases et des cartes au repos, sur la même forme que leur fond. Un seul trait, qui se referme
// exactement sur son départ. c : couleur du crayon ; w : épaisseur (sinon selon la taille).
fun Modifier.pencilEdge(shape: Shape, a: Float, c: Color = PENCIL, w: Dp = 0.dp): Modifier = if (a <= 0.01f) this else drawWithCache {
    val m = size.minDimension
    val sw = (if (w > 0.dp) w else if (m > 90.dp.toPx()) 1.6.dp else if (m < 24.dp.toPx()) 1.1.dp else 1.3.dp).toPx()
    val hs = shape as? HandShape
    val p = if (hs != null) closedPath(hs.points(size, density).inward(sw * 0.55f)) else roughOutline(shape, sw)
    onDrawWithContent {
        drawContent()
        drawPath(p, c, alpha = 0.80f * a * c.alpha, style = Stroke(sw, cap = StrokeCap.Round, join = StrokeJoin.Round))
    }
}
// Forme particulière (tuiles en biais du bandeau d'un match) : son vrai contour, suivi d'une main un peu hésitante.
private fun androidx.compose.ui.draw.CacheDrawScope.roughOutline(shape: Shape, sw: Float): Path {
    val src = when (val o = shape.createOutline(size, layoutDirection, this)) {
        is Outline.Generic -> o.path
        is Outline.Rounded -> Path().apply { addRoundRect(o.roundRect) }
        is Outline.Rectangle -> Path().apply { addRect(o.rect) }
    }
    val pm = PathMeasure().apply { setPath(src, false) }
    if (pm.length < 8f) return src
    val n = (pm.length / 3.dp.toPx()).toInt().coerceIn(16, 400)
    return closedPath(List(n) { i ->
        val d = pm.length * i / n
        val p = pm.getPosition(d); val t = pm.getTangent(d)
        val o = sw * 0.5f + (0.6f * Math.sin(d / 23.dp.toPx() + 1.0).toFloat() + 0.4f * Math.sin(d / 9.dp.toPx() + 2.0).toFloat()) * 0.4.dp.toPx()
        Pair(p.x - t.y * o, p.y + t.x * o)
    })
}
private val PENCIL = Color(0xFFA98F6A)
// Tuile du guide : fond et trait dessinés d'un coup, sans découpe (une cinquantaine à l'écran). live : en cours ; f : choisie.
fun Modifier.artTile(shape: Shape, live: Boolean, f: Boolean): Modifier =
    background(if (f) Color(0xFF4A2F1C) else if (live) Color(0xF535220F) else Color(0xF51D120B), shape).then(if (f) Modifier.artFrame(shape) else Modifier.pencilEdge(shape, 1f))

// Trait de séparation (1 dp d'épaisseur dans les autres thèmes) : tiré à main levée dans Caravage, debout ou couché.
fun Modifier.rule(c: Color): Modifier = if (!Th.atelier) background(c) else drawWithCache {
    val up = size.height > size.width
    val len = maxOf(size.width, size.height)
    val n = (len / 34.dp.toPx()).toInt().coerceIn(3, 40)
    val q = java.util.Random(len.toLong())
    val ph = q.nextFloat() * 6f
    val p = List(n + 1) { i ->
        val o = (0.7f * Math.sin(ph + i / 2.2).toFloat() + (q.nextFloat() - 0.5f) * 0.9f) * 1.1.dp.toPx()
        if (up) Pair(size.width / 2f + o, len * i / n) else Pair(len * i / n, size.height / 2f + o)
    }.toPath()
    onDrawBehind { drawPath(p, PENCIL, alpha = 0.75f, style = Stroke(1.4.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)) }
}

// Caravage : icône au trait de crayon (le grain du papier passe à travers).
fun Modifier.pencil(): Modifier = if (!Th.atelier) this else
    graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }.drawWithContent {
        // Deux passages qui ne tombent pas au même endroit : l'icône semble tracée, pas imprimée.
        rotate(-1.6f) { this@drawWithContent.drawContent() }
        rotate(2.2f) { scale(0.955f) { this@drawWithContent.drawContent() } }
        drawRect(Grain.mask, blendMode = BlendMode.DstIn)
    }

// Fond des grands écrans : une lumière chaude qui vient du coin en haut à gauche, le reste dans le noir, et le grain de la toile
// (il évite aussi les paliers visibles dans un dégradé aussi sombre).
fun Modifier.paper(): Modifier = if (!Th.atelier) this else drawWithCache {
    val c = Offset(60.dp.toPx(), -30.dp.toPx())
    val r = 780.dp.toPx()
    val l = Color(0xFF9A5428)
    val light = Brush.radialGradient(
        0f to l.copy(alpha = 0.52f), 0.35f to l.copy(alpha = 0.25f), 0.62f to l.copy(alpha = 0.09f), 1f to l.copy(alpha = 0f), center = c, radius = r
    )
    onDrawBehind {
        scale(1f, 0.74f, Offset.Zero) { drawRect(light, size = Size(size.width, size.height / 0.74f)) }
        drawRect(Grain.paper)
    }
}

// Caravage : trait de crayon sous un titre.
fun Modifier.pencilUnder(): Modifier = if (!Th.atelier) this else drawWithCache {
    val y = size.height + 1.dp.toPx()
    val r = java.util.Random(size.width.toLong())
    val p = List(9) { i -> Pair(size.width * i / 8f, y + (r.nextFloat() - 0.5f) * 1.4.dp.toPx() - i * 0.12.dp.toPx()) }.toPath()
    onDrawBehind { drawPath(p, Color(0xFFB8A88E), style = Stroke(1.2.dp.toPx(), cap = StrokeCap.Round)) }
}

// Partie remplie d'une barre d'avancement : ocre dans Caravage.
fun Modifier.barPaint(c: Color): Modifier = if (Th.atelier && c == Th.bar) background(Grain.ochre) else background(c)

// Case, bouton ou petit panneau au repos dans Caravage : terre d'ombre et trait de crayon. Rien dans les autres thèmes.
fun Modifier.artRest(shape: Shape): Modifier = if (!Th.atelier) this else cloth(false, true).pencilEdge(shape, 1f)

// Fin liseré d'un panneau ou d'une image : crayon dans Caravage, le même qu'avant ailleurs.
fun Modifier.softEdge(shape: Shape, c: Color, w: Dp = 1.dp): Modifier =
    if (!Th.atelier) border(w, c, shape) else if (c.alpha < 0.02f) this else if (w >= 2.dp) artFrame(shape) else pencilEdge(shape, 1f, if (c.alpha > 0.9f) c else PENCIL)

// Caravage : barre d'avancement des lecteurs. Un trait de crayon sur toute la largeur, la partie vue à la craie ocre,
// et un anneau de craie à la position (plein quand la barre a la sélection). upTo : fin du direct (derrière lui en replay).
@androidx.compose.runtime.Composable
fun HandLine(f: Float, modifier: Modifier, ring: Boolean = true, hot: Boolean = false, upTo: Float = 0f, thick: Dp = 4.6.dp) {
    val at = androidx.compose.runtime.rememberUpdatedState(Triple(f.coerceIn(0f, 1f), upTo.coerceIn(0f, 1f), hot))
    androidx.compose.foundation.layout.Box(modifier.drawWithCache {
        val y = size.height / 2f
        val n = (size.width / 16.dp.toPx()).toInt().coerceIn(4, 120)
        val rnd = java.util.Random(size.width.toLong())
        val line = List(n + 1) { i -> Pair(size.width * i / n, y + (0.5f * Math.sin(i / 3.0).toFloat() + (rnd.nextFloat() - 0.5f) * 0.7f) * 0.8.dp.toPx()) }.toPath()
        val r = 5.5.dp.toPx()
        val dot = handRect(2 * r, 2 * r, 0f, r, 0.35.dp.toPx(), 3.dp.toPx(), 0.1f).toPath()
        fun st(w: Dp) = Stroke(w.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
        onDrawBehind {
            val (a, live, on) = at.value
            drawPath(line, Color(0xFFB8A88E), alpha = 0.55f, style = st(1.5.dp))
            if (live > a) clipRect(right = size.width * live) { drawPath(line, Th.sel, alpha = 0.55f, style = st(2.4.dp)) }
            if (a > 0f) clipRect(right = size.width * a) { drawPath(line, Grain.ochre, style = st(thick)) }
            if (ring) translate((size.width * a - r).coerceIn(0f, size.width - 2 * r), y - r) {
                drawCircle(if (on) Th.sel else Color(0xFF1C120C), r, Offset(r, r))
                drawPath(dot, Grain.chalk, style = st(2.4.dp))
            }
        }
    })
}

// ----- Chiffres à la craie (score et minute d'un match) -----
// Chaque chiffre est un ou deux traits, dans une case de 1 sur 1,6, tracés dans l'ordre où une main les écrit.
internal val DIGITS: Map<Char, List<String>> = mapOf(
    '0' to listOf("M.52 0 C.12 -.02 0 .48 0 .8 C0 1.22 .15 1.6 .5 1.6 C.9 1.6 1 1.15 1 .8 C1 .4 .9 .02 .42 .05"),
    '1' to listOf("M.18 .36 L.6 0 L.57 1.6"),
    '2' to listOf("M.05 .4 C.1 -.02 .95 -.1 .95 .42 C.95 .8 .3 1.1 .02 1.58 L1 1.54"),
    '3' to listOf("M.08 .2 C.4 -.15 .95 .05 .88 .42 C.82 .7 .5 .75 .35 .75 C.7 .72 1 .95 .95 1.2 C.88 1.65 .3 1.7 .02 1.38"),
    '4' to listOf("M.7 0 L.02 1.1 L1 1.05", "M.74 .6 L.7 1.6"),
    '5' to listOf("M.92 .02 L.2 .05 L.12 .7 C.5 .5 .98 .7 .95 1.12 C.92 1.6 .35 1.72 .05 1.42"),
    '6' to listOf("M.85 .05 C.35 .15 .02 .8 .05 1.15 C.1 1.7 .95 1.7 .95 1.15 C.95 .7 .3 .65 .07 1.1"),
    '7' to listOf("M.03 .05 L.97 .02 C.7 .5 .45 1 .4 1.6"),
    '8' to listOf("M.8 .2 C.5 -.15 .1 .05 .15 .4 C.2 .75 .9 .75 .95 1.18 C.95 1.7 .05 1.7 .05 1.2 C.05 .8 .85 .75 .85 .35 C.84 .2 .8 .15 .75 .12"),
    '9' to listOf("M.93 .45 C.7 .95 .05 .85 .07 .42 C.1 -.1 .9 -.1 .93 .42 C.95 .9 .85 1.3 .6 1.6"),
    '\'' to listOf("M.3 0 L.15 .4"),
    '-' to listOf("M0 .85 L.85 .8"),
    '+' to listOf("M0 .85 L.8 .82", "M.42 .45 L.4 1.25")
)
// Largeur d'un signe, espace compris (pour une hauteur de 1,6).
internal fun digitW(c: Char): Float = (when (c) { '1' -> 0.75f; '\'' -> 0.45f; '-', '+' -> 0.85f; else -> 1f }) + 0.42f
// Seulement si tout peut s'écrire à la craie (« 67' », « 45'+2' ») ; « Mi-temps » reste un texte.
internal fun chalkable(t: String): Boolean = t.isNotEmpty() && t.all { it in DIGITS }

// Un nombre à la craie. S'il change pendant qu'on regarde (but marqué), le nouveau se trace sous les yeux ; à l'ouverture il est déjà là.
@androidx.compose.runtime.Composable
fun ChalkNum(t: String, h: Dp, modifier: Modifier = Modifier, ochre: Boolean = false, c: Color = Color(0xFFFBF1DA)) {
    val seen = remember { arrayOf(t) }
    val p = remember(t) { Animatable(if (seen[0] == t) 1f else 0f) }
    LaunchedEffect(t) { seen[0] = t; if (p.value < 1f) p.animateTo(1f, tween(900, delayMillis = 150, easing = LinearOutSlowInEasing)) }
    val meter = remember { PathMeasure() }
    val part = remember { Path() }
    val w = h * ((t.fold(0f) { s, ch -> s + digitW(ch) } - 0.42f) / 1.6f)
    androidx.compose.foundation.layout.Box(modifier.then(Modifier.sizeOf(w + h * 0.12f, h * 1.12f)).drawWithCache {
        val k = h.toPx() / 1.6f
        val o0 = h.toPx() * 0.06f
        val sw = (h.toPx() * 0.105f).coerceAtLeast(1.5.dp.toPx())
        val lines = ArrayList<Path>()
        var x = o0
        for (ch in t) {
            for (d in DIGITS[ch].orEmpty()) lines.add(Path().also { q ->
                q.addPath(androidx.compose.ui.graphics.vector.PathParser().parsePathString(d).toPath())
                q.transform(androidx.compose.ui.graphics.Matrix().apply { translate(x, o0); scale(k, k) })
            })
            x += digitW(ch) * k
        }
        // Petits chiffres : couleur pleine (le grain de la craie les rendrait difficiles à lire).
        val brush: Brush = if (h < 15.dp) androidx.compose.ui.graphics.SolidColor(if (ochre) Th.bar else Th.sel) else if (ochre) Grain.ochre else Grain.chalk
        val st = Stroke(sw, cap = StrokeCap.Round, join = StrokeJoin.Round)
        onDrawBehind {
            val a = p.value * lines.size
            lines.forEachIndexed { i, l ->
                val f = (a - i).coerceIn(0f, 1f)
                if (f >= 0.999f) drawPath(l, brush, alpha = c.alpha, style = st)
                else if (f > 0.01f) { meter.setPath(l, false); part.reset(); meter.getSegment(0f, meter.length * f, part, true); drawPath(part, brush, alpha = c.alpha, style = st) }
            }
        }
    })
}
private fun Modifier.sizeOf(w: Dp, h: Dp): Modifier = layout { m, _ ->
    val a = w.roundToPx(); val b = h.roundToPx()
    val pl = m.measure(androidx.compose.ui.unit.Constraints.fixed(a, b))
    layout(a, b) { pl.place(0, 0) }
}

// « En direct » : le mot, entouré d'un coup de crayon rouge (Caravage).
fun Modifier.redPencil(): Modifier = if (!Th.atelier) this else
    pencilEdge(HandShape(5f, 0, 3), 1f, Color(0xFFE05A44), 1.4.dp).pad(6.dp, 1.dp)
private fun Modifier.pad(h: Dp, v: Dp): Modifier = layout { m, c ->
    val x = h.roundToPx(); val y = v.roundToPx()
    val pl = m.measure(c.copy(minWidth = 0, minHeight = 0).offset(-2 * x, -2 * y))
    layout(pl.width + 2 * x, pl.height + 2 * y) { pl.place(x, y) }
}
