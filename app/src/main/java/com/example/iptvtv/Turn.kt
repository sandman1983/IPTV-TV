package com.example.iptvtv

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.border
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.GraphicsLayerScope
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay

// Un seul mouvement dans toute l'app : une chose se retourne quand on demande à voir son autre face.
// Cartes horizontales (Haut : les programmes de la chaîne) et score (but). Pas dans le guide : essayé, retiré. Rien pendant une touche maintenue.

internal const val TURN_MS = 360         // une carte
internal const val TURN_STEP = 45        // retard de la suivante
internal const val TURN_ROW = TURN_MS + 5 * TURN_STEP

// Avancement (0..1) de la carte n° k quand la rangée en est à f (0..1).
internal fun turnPart(f: Float, k: Float): Float = ((f * TURN_ROW - k.coerceIn(0f, 5f) * TURN_STEP) / TURN_MS).coerceIn(0f, 1f)

// Angle d'une face ; 90 : cachée. La face avant part, puis le dos arrive : jamais les deux, jamais à l'envers.
internal fun turnAngle(u: Float, back: Boolean): Float =
    if (!back) { if (u >= 0.5f) 90f else -90f * Math.pow((u * 2f).toDouble(), 1.6).toFloat() }
    else { if (u <= 0.5f) 90f else (2f - 2f * u).let { 90f * it * it * it } }

// À appeler dans un graphicsLayer.
internal fun GraphicsLayerScope.turnFace(u: Float, back: Boolean) {
    val a = turnAngle(u, back)
    rotationY = a
    cameraDistance = 7.6f * density
    if (a >= 90f) alpha = 0f
}

// Score : à un but, seul le chiffre qui change se retourne, puis reste un moment dans la couleur du thème.
// who : l'équipe ; une autre équipe à la même place n'est pas un but.
@Composable
fun TurnNum(n: Int, who: Any?, c: Color, size: TextUnit, weight: FontWeight, modifier: Modifier = Modifier) {
    val seen = remember(who) { intArrayOf(n) }
    val old = remember(who, n) { seen[0] }
    val p = remember(who, n) { Animatable(if (old == n) 1f else 0f) }
    var hot by remember(who, n) { mutableStateOf(n > old) }
    LaunchedEffect(p) {
        seen[0] = n
        if (p.value < 1f) p.animateTo(1f, tween(560, delayMillis = 200, easing = LinearEasing))
        if (hot) { delay(3000); hot = false }
    }
    val half by remember(p) { derivedStateOf { p.value > 0.5f } }
    // Texte sombre (sur une sélection claire) : il garde sa couleur, sinon il ne se verrait plus.
    val lit = animateFloatAsState(if (hot) 1f else 0f, tween(if (hot) 1 else 500), label = "goalInk")
    val ink = if (half && c.luminance() > 0.4f) androidx.compose.ui.graphics.lerp(c, Th.sel, lit.value) else c
    Text(
        (if (half) n else old).toString(), color = ink, fontSize = size, fontWeight = weight, maxLines = 1, softWrap = false,
        modifier = modifier.graphicsLayer {
            rotationX = turnAngle(p.value, half)
            cameraDistance = 6f * density
        }
    )
}

// Fin cadre autour du match où un but vient d'être marqué, trois secondes.
@Composable
fun Modifier.goalEdge(who: Any?, total: Int, shape: Shape): Modifier {
    val seen = remember(who) { intArrayOf(total) }
    var on by remember(who, total) { mutableStateOf(total > seen[0]) }
    LaunchedEffect(who, total) { seen[0] = total; if (on) { delay(3000); on = false } }
    val a by animateFloatAsState(if (on) 1f else 0f, tween(if (on) 200 else 600), label = "goalEdge")
    return if (a < 0.01f) this else border(1.5.dp, Th.sel.copy(alpha = a), shape)
}
