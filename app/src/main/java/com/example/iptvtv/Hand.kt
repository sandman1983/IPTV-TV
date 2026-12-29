package com.example.iptvtv

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection

// Formes du thème Caravage : aucune n'est droite ni ronde pour de vrai. Quatre coins décalés, quatre arrondis différents,
// des côtés qui penchent ou se bombent un peu ; les boutons sont des ronds légèrement écrasés.
// Le fond, la découpe, le crayon et la craie suivent tous la même forme : rien ne dépasse.

// Points du contour (sens des aiguilles d'une montre) pour une taille en pixels. u : pixels par dp ; r : arrondi en pixels ;
// round : bouton rond ou pilule. Les tirages ne dépendent que de seed : une forme qui change de taille ne se met pas à trembler.
internal fun handPoints(w: Float, h: Float, r: Float, round: Boolean, seed: Int, u: Float): List<Pair<Float, Float>> {
    if (w < 1f || h < 1f) return emptyList()
    val q = java.util.Random(seed * 7919L + 41L)
    repeat(3) { q.nextFloat() }
    fun j() = q.nextFloat() * 2f - 1f
    val m = minOf(w, h)
    if (round && maxOf(w, h) < m * 1.15f) {
        // Rond : un peu écrasé, penché, jamais deux fois pareil.
        val sq = 0.91f + q.nextFloat() * 0.05f
        val rot = q.nextFloat() * 3f
        val cr = Math.cos(rot.toDouble()).toFloat(); val sr = Math.sin(rot.toDouble()).toFloat()
        return List(14) { i ->
            val a = i * 2 * Math.PI / 14
            // Points de contrôle : la courbe passe un peu à l'intérieur, d'où 1,02.
            val e = 1.02f + j() * 0.028f
            val x = Math.cos(a).toFloat() * e; val y = Math.sin(a).toFloat() * e * sq
            Pair((w / 2f) * (1f + (x * cr - y * sr) * 0.985f).coerceIn(0f, 2f), (h / 2f) * (1f + (x * sr + y * cr) * 0.985f).coerceIn(0f, 2f))
        }
    }
    val a = minOf(2.1f * u, m * 0.065f)
    val b = minOf(1.8f * u, m * 0.055f)
    val cs = listOf(0f to 0f, w to 0f, w to h, 0f to h).mapIndexed { i, (x, y) ->
        val dx = a * (0.9f + j() * 0.9f); val dy = a * (0.9f + j() * 0.9f)
        Pair(if (i == 0 || i == 3) x + dx else x - dx, if (i < 2) y + dy else y - dy)
    }
    val rs = List(4) { (r * (if (round) 0.95f + j() * 0.12f else 1f + j() * 0.42f)).coerceIn(0f, m * 0.48f) }
    val sides = List(4) { i ->
        val p = cs[i]; val n = cs[(i + 1) % 4]
        val bow = j() * b; val ph = q.nextFloat() * 6f
        val len = Math.hypot((n.first - p.first).toDouble(), (n.second - p.second).toDouble()).toFloat().coerceAtLeast(1f)
        val ux = (n.first - p.first) / len; val uy = (n.second - p.second) / len
        val s0 = rs[i]; val l = (len - rs[i] - rs[(i + 1) % 4]).coerceAtLeast(1f)
        val k = (l / (36f * u)).toInt().coerceIn(2, 26)
        List(k + 1) { t ->
            val f = t / k.toFloat()
            val o = bow * Math.sin(Math.PI * f).toFloat() * minOf(1f, l / (100f * u)) + 0.28f * b * Math.sin(ph + f * l / (43.0 * u)).toFloat() * minOf(1f, l / (75f * u))
            Pair((p.first + ux * (s0 + l * f) - uy * o).coerceIn(0f, w), (p.second + uy * (s0 + l * f) + ux * o).coerceIn(0f, h))
        }
    }
    val out = ArrayList<Pair<Float, Float>>()
    for (i in 0 until 4) {
        out.addAll(sides[i])
        val k = cs[(i + 1) % 4]; val e = sides[i].last(); val g = sides[(i + 1) % 4].first()
        out.add(Pair((e.first + 2 * k.first) / 3f, (e.second + 2 * k.second) / 3f))
        out.add(Pair((g.first + 2 * k.first) / 3f, (g.second + 2 * k.second) / 3f))
    }
    return out
}

// Même contour, rentré de d pixels (négatif : autour, dehors).
internal fun List<Pair<Float, Float>>.inward(d: Float): List<Pair<Float, Float>> = if (d == 0f || size < 3) this else List(size) { i ->
    val a = this[(i + size - 1) % size]; val b = this[(i + 1) % size]
    val tx = b.first - a.first; val ty = b.second - a.second
    val l = Math.hypot(tx.toDouble(), ty.toDouble()).toFloat().coerceAtLeast(0.001f)
    Pair(this[i].first - ty / l * d, this[i].second + tx / l * d)
}

// Le crayon : il part d'un endroit au hasard, fait le tour et repasse un peu sur son départ sans tomber juste dessus.
internal fun List<Pair<Float, Float>>.handStroke(seed: Int, off: Float): List<Pair<Float, Float>> {
    if (size < 6) return this
    val q = java.util.Random(seed * 31L + 7L); q.nextFloat()
    val k = q.nextInt(size / 2)
    val o = drop(k) + take(k)
    val back = o.take(4).inwardOpen(off)
    return o + back
}
private fun List<Pair<Float, Float>>.inwardOpen(d: Float): List<Pair<Float, Float>> = mapIndexed { i, p ->
    val a = this[maxOf(0, i - 1)]; val b = this[minOf(size - 1, i + 1)]
    val tx = b.first - a.first; val ty = b.second - a.second
    val l = Math.hypot(tx.toDouble(), ty.toDouble()).toFloat().coerceAtLeast(0.001f)
    val g = d * i / (size - 1)
    Pair(p.first - ty / l * g, p.second + tx / l * g)
}

internal fun closedPath(p: List<Pair<Float, Float>>): Path = Path().also { o ->
    if (p.size < 3) return@also
    val n = p.size
    o.moveTo((p[n - 1].first + p[0].first) / 2f, (p[n - 1].second + p[0].second) / 2f)
    for (i in 0 until n) { val b = p[(i + 1) % n]; o.quadraticBezierTo(p[i].first, p[i].second, (p[i].first + b.first) / 2f, (p[i].second + b.second) / 2f) }
    o.close()
}

data class HandShape(val r: Float, val pct: Int, val seed: Int) : Shape {
    internal fun points(size: Size, density: Float): List<Pair<Float, Float>> {
        val m = minOf(size.width, size.height)
        val round = pct >= 50 || r * density >= m / 2f - 0.5f
        return handPoints(size.width, size.height, if (pct > 0) m * minOf(pct, 50) / 100f else r * density, round, seed, density)
    }
    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density): Outline {
        val k = Key(size.width, size.height, this, density.density)
        return synchronized(kept) { kept.getOrPut(k) { Outline.Generic(closedPath(points(size, density.density))) } }
    }
    private data class Key(val w: Float, val h: Float, val s: HandShape, val d: Float)
    private companion object {
        // Chaque forme n'est calculée qu'une fois : les listes et le guide qui défilent retrouvent les leurs.
        val kept = object : LinkedHashMap<Key, Outline>(256, 0.75f, true) {
            override fun removeEldestEntry(e: MutableMap.MutableEntry<Key, Outline>): Boolean = size > 400
        }
    }
}

// Numéro de main d'un élément sans identifiant (ligne de réglages…) : gardé tant qu'il est à l'écran.
private var nextSeed = 0
@Composable
fun handSeed(): Int = remember { nextSeed = (nextSeed + 1) % 97; nextSeed }
