package com.example.iptvtv

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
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
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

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
    val chalk: Brush by lazy { rough(0xFBF1DA, 3, 0.30f) }
    val ochre: Brush by lazy { rough(0xE0A83C, 5, 0.24f) }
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
    val n = (len / step).toInt().coerceIn(12, 160)
    return List(n + 1) { i ->
        val d = len * i / n
        val p = at(start + d)
        val o = amp * (0.6f * Math.sin(ph + d / (step * 5.0)).toFloat() + (rnd.nextFloat() - 0.5f) * 0.8f)
        Pair(p[0] + p[2] * o, p[1] + p[3] * o)
    }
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
        val main = handRect(size.width, size.height, i, r, 0.7.dp.toPx(), step).toPath()
        val thin = handRect(size.width, size.height, i + 0.8.dp.toPx(), r, 1.1.dp.toPx(), step * 1.3f, 0.3f).toPath()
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
fun Modifier.artFrame(shape: Shape, g: Float = 1f, inset: Dp = 1.8.dp, width: Dp = 2.6.dp): Modifier =
    chalk(shape, g, inset, width)

// Ligne choisie d'une liste.
fun Modifier.artRow(shape: Shape): Modifier =
    background(TILE_DARK, shape).background(Th.sel.copy(alpha = 0.06f), shape).artFrame(shape, inset = 1.dp)

// Boutons : au repos, terre d'ombre ; choisi, le drap rouge du Caravage, éclairé d'un côté (la craie en fait le tour).
// Rien dans les autres thèmes.
fun Modifier.cloth(f: Boolean, rest: Boolean = false): Modifier =
    if (!Th.atelier || (!f && !rest)) this
    else background(Brush.linearGradient(if (f) listOf(Color(0xFFB5301F), Color(0xFF82190F), Color(0xFF4C0C08)) else listOf(Color(0xE63A2417), Color(0xE6170D08))))

// Caravage : contour au crayon des cases et des cartes au repos.
fun Modifier.pencilEdge(shape: Shape, a: Float): Modifier = if (a <= 0.01f) this else drawWithCache {
    val sw = 1.1.dp.toPx()
    val p = handRect(size.width, size.height, sw * 0.8f, shape.corner(size, this), 0.45.dp.toPx(), 15.dp.toPx(), 0.02f).toPath()
    onDrawWithContent { drawContent(); drawPath(p, Color(0xFF9A8060), alpha = 0.62f * a, style = Stroke(sw, cap = StrokeCap.Round, join = StrokeJoin.Round)) }
}

// Caravage : icône au trait de crayon (le grain du papier passe à travers).
fun Modifier.pencil(): Modifier = if (!Th.atelier) this else
    graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }.drawWithContent { drawContent(); drawRect(Grain.mask, blendMode = BlendMode.DstIn) }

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
