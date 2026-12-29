package com.example.iptvtv

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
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

// Thèmes « Atelier » (dessiné à la main : fusain, craie blanche, sanguine) et « Projecteur » (seulement de la lumière) :
// tout leur dessin est ici. Les autres thèmes n'entrent jamais dans ces fonctions (Th.atelier / Th.beam / Th.art).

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
    val chalk: Brush by lazy { rough(0xFBF8F0, 3, 0.30f) }
    val red: Brush by lazy { rough(0xE08A5F, 5, 0.24f) }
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

// Projecteur : bord éclairé par le haut, qui s'éteint vers le bas, et un peu de lumière sur l'élément.
private fun Modifier.rimLight(shape: Shape, g: Float, inset: Dp): Modifier = drawWithCache {
    val i = inset.toPx(); val sw = 1.5.dp.toPx()
    val s = Size((size.width - 2 * i - sw).coerceAtLeast(1f), (size.height - 2 * i - sw).coerceAtLeast(1f))
    val o = shape.createOutline(s, layoutDirection, this)
    val edge = Brush.verticalGradient(0f to Th.sel.copy(alpha = 0.95f * g), 0.5f to Th.sel.copy(alpha = 0.5f * g), 1f to Th.sel.copy(alpha = 0.22f * g), startY = 0f, endY = s.height)
    val top = Brush.verticalGradient(0f to Th.sel.copy(alpha = 0.10f * g), 0.5f to Color.Transparent, startY = 0f, endY = s.height)
    onDrawWithContent {
        drawContent()
        drawContext.transform.translate(i + sw / 2f, i + sw / 2f)
        drawOutline(o, top)
        drawOutline(o, edge, style = Stroke(sw))
        drawContext.transform.translate(-i - sw / 2f, -i - sw / 2f)
    }
}

private fun androidx.compose.ui.graphics.drawscope.DrawScope.drawOutline(o: Outline, b: Brush, style: androidx.compose.ui.graphics.drawscope.DrawStyle = androidx.compose.ui.graphics.drawscope.Fill) {
    when (o) {
        is Outline.Rounded -> drawPath(Path().apply { addRoundRect(o.roundRect) }, b, style = style)
        is Outline.Generic -> drawPath(o.path, b, style = style)
        is Outline.Rectangle -> drawRect(b, topLeft = o.rect.topLeft, size = o.rect.size, style = style)
    }
}

// Flaque de lumière derrière l'élément choisi : elle déborde (à placer avant tout découpage).
private fun Modifier.pool(g: Float, spread: Float): Modifier = drawBehind {
    val rx = size.width * (0.5f + spread); val ry = size.height * 0.5f + size.width * spread * 0.6f
    if (rx <= 0f || ry <= 0f) return@drawBehind
    val c = Offset(size.width / 2f, size.height / 2f)
    scale(1f, ry / rx, c) {
        drawCircle(
            Brush.radialGradient(0f to Th.sel.copy(alpha = 0.34f * g), 0.55f to Th.sel.copy(alpha = 0.15f * g), 1f to Color.Transparent, center = c, radius = rx),
            radius = rx, center = c
        )
    }
}

// ----- Ce que le reste de l'app utilise -----

// Cadre de l'élément choisi, à la place du cadre de verre des autres thèmes.
fun Modifier.artFrame(shape: Shape, g: Float = 1f, inset: Dp = 1.8.dp, width: Dp = 2.6.dp): Modifier =
    if (Th.atelier) chalk(shape, g, inset, width) else rimLight(shape, g, inset.coerceAtLeast(0.dp))

// Carte choisie : dans Projecteur, la lumière déborde autour.
fun Modifier.artCard(shape: Shape, g: Float = 1f, inset: Dp = 1.8.dp): Modifier =
    (if (Th.beam) pool(g, 0.34f) else this).artFrame(shape, g, inset)

// Ligne choisie d'une liste.
fun Modifier.artRow(shape: Shape): Modifier =
    if (Th.atelier) background(TILE_DARK, shape).background(Th.sel.copy(alpha = 0.06f), shape).artFrame(shape, inset = 1.dp)
    else pool(0.8f, 0.10f).background(Th.cell.copy(alpha = 0.6f), shape).background(
        Brush.horizontalGradient(0f to Th.sel.copy(alpha = 0.10f), 0.4f to Th.sel.copy(alpha = 0.26f), 1f to Th.sel.copy(alpha = 0.08f)), shape
    ).artFrame(shape, inset = 0.dp)

// Projecteur : ce qui n'est pas choisi reste dans l'ombre. Rien dans les autres thèmes.
fun Modifier.unlit(on: Boolean, low: Float = 0.6f): Modifier = if (!Th.beam) this else composed {
    val a by animateFloatAsState(if (on) 1f else low, tween(180), label = "unlit")
    this.graphicsLayer { alpha = a; compositingStrategy = CompositingStrategy.ModulateAlpha }
}

// Atelier : contour au crayon des cases et des cartes au repos.
fun Modifier.pencilEdge(shape: Shape, a: Float): Modifier = if (a <= 0.01f) this else drawWithCache {
    val sw = 1.1.dp.toPx()
    val p = handRect(size.width, size.height, sw * 0.8f, shape.corner(size, this), 0.45.dp.toPx(), 15.dp.toPx(), 0.02f).toPath()
    onDrawWithContent { drawContent(); drawPath(p, Color(0xFFA39C90), alpha = 0.62f * a, style = Stroke(sw, cap = StrokeCap.Round, join = StrokeJoin.Round)) }
}

// Atelier : icône au trait de crayon (le grain du papier passe à travers).
fun Modifier.pencil(): Modifier = if (!Th.atelier) this else
    graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }.drawWithContent { drawContent(); drawRect(Grain.mask, blendMode = BlendMode.DstIn) }

// Atelier : grain du papier sur les fonds pleins.
fun Modifier.paper(): Modifier = if (!Th.atelier) this else drawBehind { drawRect(Grain.paper) }

// Atelier : trait de crayon sous un titre.
fun Modifier.pencilUnder(): Modifier = if (!Th.atelier) this else drawWithCache {
    val y = size.height + 1.dp.toPx()
    val r = java.util.Random(size.width.toLong())
    val p = List(9) { i -> Pair(size.width * i / 8f, y + (r.nextFloat() - 0.5f) * 1.4.dp.toPx() - i * 0.12.dp.toPx()) }.toPath()
    onDrawBehind { drawPath(p, Color(0xFFB9B2A6), style = Stroke(1.2.dp.toPx(), cap = StrokeCap.Round)) }
}

// Partie remplie d'une barre d'avancement : sanguine dans Atelier.
fun Modifier.barPaint(c: Color): Modifier = if (Th.atelier && c == Th.bar) background(Grain.red) else background(c)
