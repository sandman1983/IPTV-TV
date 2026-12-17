package com.example.iptvtv

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

// Écran de démarrage : affiché une seule fois par lancement (le drapeau est remis à zéro quand on quitte l'app).
object SplashState {
    @Volatile var done = false
    // Passe à true quand les chaînes et le guide sont chargés (renseigné par l'écran principal).
    var ready by androidx.compose.runtime.mutableStateOf(false)
}

private val SP_BG = Color(0xFF06070B)
private val SP_GOLD = Color(0xFFD4AF6A)

// Petites aides pour la séquence d'ouverture (t en secondes).
private fun seg(t: Float, start: Float, dur: Float) = ((t - start) / dur).coerceIn(0f, 1f)
private fun easeOut(x: Float) = 1f - (1f - x) * (1f - x) * (1f - x)
// Léger rebond à la fin (dépasse un peu puis revient).
private fun easeBack(x: Float): Float { val c1 = 1.70158f; val c3 = c1 + 1f; val y = x - 1f; return 1f + c3 * y * y * y + c1 * y * y }

// Séquence (en secondes) : ×1,4 par rapport à la version précédente — environ 2 s de plus (≈ 7 s au total).
private const val T_RING = 0f;    private const val D_RING = 1.4f
private const val T_DIA = 0.85f;  private const val D_DIA = 1.4f
private const val T_PLAY = 2.05f; private const val D_PLAY = 0.9f
private const val T_TXT = 2.75f;  private const val S_TXT = 0.22f; private const val D_TXT = 0.75f
private const val T_TV = 4.05f
private const val T_HALO = 3.65f; private const val D_HALO = 1.7f
private const val T_SHINE = 4.9f; private const val D_SHINE = 1.95f
private const val T_END = 6.95f

@Composable
fun SplashScreen(maxWaitMs: Int = 30000, onDone: () -> Unit) {
    val fade = remember { Animatable(1f) }
    val prog = remember { Animatable(0f) }
    // Séquence d'ouverture (≈ 3 s) : l'anneau se dessine, le losange tourne, le « play » apparaît, les lettres montent,
    // puis un reflet passe une fois. Tout se joue au début, avant que l'accueil ne charge derrière (pas d'à-coups).
    // Les valeurs ne sont lues qu'au dessin (Canvas / graphicsLayer) : pas de recomposition pendant l'animation.
    val t = remember { Animatable(0f) }
    val zoom = remember { Animatable(1f) }
    // Se ferme quand l'accueil est prêt (minimum 3 s, maximum 30 s), puis laisse 2 s aux images pour s'afficher.
    LaunchedEffect(Unit) {
        val t0 = System.currentTimeMillis()
        // L'intro ne démarre qu'une fois l'écran vraiment affiché (+ 0,4 s) : au lancement, les premières images
        // sont perdues pendant que l'app démarre, et l'anneau était déjà dessiné quand l'écran apparaissait.
        launch {
            androidx.compose.runtime.withFrameNanos { }
            kotlinx.coroutines.delay(400)
            t.animateTo(T_END, tween((T_END * 1000).toInt(), easing = LinearEasing))
        }
        launch { prog.animateTo(0.9f, tween(maxWaitMs, easing = LinearEasing)) }
        kotlinx.coroutines.withTimeoutOrNull(maxWaitMs.toLong()) {
            androidx.compose.runtime.snapshotFlow { SplashState.ready }.first { it }
        }
        val el = System.currentTimeMillis() - t0
        // Minimum : la fin de l'intro (≈ 5,4 s), pour qu'elle soit toujours vue en entier.
        val minMs = 400L + (T_END * 1000).toLong() + 100L
        if (el < minMs) kotlinx.coroutines.delay(minMs - el)
        prog.animateTo(1f, tween(1800))
        // Sortie : le logo grossit un peu en s'effaçant (comme Apple TV).
        launch { zoom.animateTo(1.12f, tween(450)) }
        fade.animateTo(0f, tween(450))
        onDone()
    }
    val inf = rememberInfiniteTransition(label = "sp")
    val glow by inf.animateFloat(0.75f, 1f, infiniteRepeatable(tween(2200), RepeatMode.Reverse), label = "glow")

    Box(Modifier.fillMaxSize().alpha(fade.value).background(SP_BG)) {
        // Halo doré sur toute la surface de l'écran, derrière le logo (plus jamais coupé par le cadre du logo).
        // Il apparaît après le logo, puis respire doucement. Centre = centre de l'anneau (même calcul que le logo).
        Canvas(Modifier.fillMaxSize().graphicsLayer { scaleX = zoom.value; scaleY = zoom.value }) {
            val haloIn = easeOut(seg(t.value, T_HALO, D_HALO))
            if (haloIn > 0f) {
                val c = Offset(size.width / 2f, size.height / 2f - 165.dp.toPx() + 118.dp.toPx())
                val hr = 230.dp.toPx()
                drawCircle(
                    Brush.radialGradient(listOf(SP_GOLD.copy(alpha = 0.16f * glow * haloIn), Color.Transparent), center = c, radius = hr),
                    radius = hr, center = c
                )
            }
        }
        Column(Modifier.align(Alignment.Center), horizontalAlignment = Alignment.CenterHorizontally) {
            Box(
                Modifier.size(520.dp, 330.dp)
                    .graphicsLayer {
                        scaleX = zoom.value; scaleY = zoom.value
                        // Calque séparé seulement pendant le reflet (pour qu'il ne touche que le logo et les lettres).
                        compositingStrategy = if (t.value in T_SHINE..(T_SHINE + D_SHINE)) CompositingStrategy.Offscreen else CompositingStrategy.Auto
                    }
                    .drawWithContent {
                        drawContent()
                        val tv = t.value
                        if (tv in T_SHINE..(T_SHINE + D_SHINE)) {
                            // Reflet : une bande claire qui traverse une fois, uniquement sur ce qui est dessiné (SrcAtop).
                            val p = easeOut(seg(tv, T_SHINE, D_SHINE))
                            val bw = size.width * 0.22f
                            val x = -bw + (size.width + 2 * bw) * p
                            drawRect(
                                Brush.horizontalGradient(
                                    listOf(Color.Transparent, Color.White.copy(alpha = 0.45f), Color.Transparent),
                                    startX = x - bw / 2, endX = x + bw / 2
                                ),
                                blendMode = BlendMode.SrcAtop
                            )
                        }
                    },
                contentAlignment = Alignment.Center
            ) {
                Canvas(Modifier.fillMaxSize()) {
                    val tv = t.value
                    val c = Offset(size.width / 2f, 118.dp.toPx())
                    // 1) L'anneau se dessine comme un trait de stylo (0 – 0,6 s).
                    val r = 107.dp.toPx()
                    val ring = easeOut(seg(tv, T_RING, D_RING))
                    if (ring > 0f) drawArc(
                        SP_GOLD.copy(alpha = 0.55f), startAngle = -90f, sweepAngle = 360f * ring, useCenter = false,
                        topLeft = Offset(c.x - r, c.y - r), size = Size(2 * r, 2 * r),
                        style = Stroke(1.5.dp.toPx(), cap = StrokeCap.Round)
                    )
                    // 2) Le losange tourne et grandit jusqu'à sa place (0,4 – 1,0 s).
                    val dg = easeBack(seg(tv, T_DIA, D_DIA))
                    if (dg > 0f) {
                        val side = 62.dp.toPx() * dg
                        rotate(-45f + 90f * dg, pivot = c) {
                            drawRoundRect(
                                SP_GOLD.copy(alpha = seg(tv, T_DIA, 0.3f)), topLeft = Offset(c.x - side / 2, c.y - side / 2), size = Size(side, side),
                                cornerRadius = CornerRadius(9.dp.toPx() * dg), style = Stroke(3.dp.toPx())
                            )
                        }
                    }
                    // 3) Le « play » apparaît avec un petit rebond (0,9 – 1,3 s).
                    val tp = easeBack(seg(tv, T_PLAY, D_PLAY))
                    if (tp > 0f) {
                        val k = tp
                        val tri = Path().apply {
                            moveTo(c.x - 9.dp.toPx() * k, c.y - 21.dp.toPx() * k)
                            lineTo(c.x + 21.dp.toPx() * k, c.y)
                            lineTo(c.x - 9.dp.toPx() * k, c.y + 21.dp.toPx() * k)
                            close()
                        }
                        drawPath(tri, SP_GOLD)
                    }
                }
                // 4) E-L-I-T-E monte lettre par lettre, puis « TV » en doré (1,2 – 2,15 s).
                Row(
                    Modifier.align(Alignment.BottomCenter).padding(bottom = 14.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    val letters = listOf("E", "L", "I", "T", "E", " ", "TV")
                    letters.forEachIndexed { i, ch ->
                        val start = if (ch == "TV") T_TV else T_TXT + S_TXT * i
                        val gold = ch == "TV"
                        Text(
                            ch,
                            color = if (gold) SP_GOLD else Color(0xFFF5F2EA),
                            fontWeight = if (gold) FontWeight.Bold else FontWeight.Light,
                            fontSize = 64.sp, letterSpacing = 14.sp, maxLines = 1, softWrap = false,
                            modifier = Modifier.graphicsLayer {
                                val a = easeOut(seg(t.value, start, D_TXT))
                                alpha = a
                                translationY = (1f - a) * 14.dp.toPx()
                            }
                        )
                    }
                }
            }
        }
        // Barre de chargement + texte
        Column(Modifier.align(Alignment.BottomCenter).padding(bottom = 76.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Box(Modifier.width(280.dp).height(3.dp).background(Color(0x33FFFFFF))) {
                Box(
                    Modifier.fillMaxWidth(prog.value.coerceIn(0f, 1f)).height(3.dp).background(SP_GOLD)
                )
            }
            Spacer(Modifier.height(18.dp))
            Text("Getting everything ready…", color = Color(0xFF8E8A80), fontSize = 15.sp, letterSpacing = 2.sp)
        }
        Text(
            "v1.0", color = Color(0xFF5F5C55), fontSize = 12.sp, letterSpacing = 1.sp,
            modifier = Modifier.align(Alignment.BottomEnd).padding(end = 70.dp, bottom = 50.dp)
        )
    }
}

@Composable
private fun buildAnnotated(): androidx.compose.ui.text.AnnotatedString =
    androidx.compose.ui.text.buildAnnotatedString {
        pushStyle(androidx.compose.ui.text.SpanStyle(color = Color(0xFFF5F2EA), fontWeight = FontWeight.Light))
        append("ELITE")
        pop()
        pushStyle(androidx.compose.ui.text.SpanStyle(color = SP_GOLD, fontWeight = FontWeight.Bold))
        append(" TV")
        pop()
    }

// Petit logo (anneau + losange + "play") utilisé dans l'en-tête de l'accueil.
@Composable
fun EliteLogo(modifier: Modifier = Modifier) {
    Canvas(modifier) {
        val c = Offset(size.width / 2f, size.height / 2f)
        val r = size.minDimension / 2f - 1.5.dp.toPx()
        drawCircle(SP_GOLD, radius = r, center = c, style = Stroke(1.6.dp.toPx()))
        val side = r * 0.58f
        rotate(45f, pivot = c) {
            drawRoundRect(
                SP_GOLD, topLeft = Offset(c.x - side / 2, c.y - side / 2), size = Size(side, side),
                cornerRadius = CornerRadius(side * 0.16f), style = Stroke(1.8.dp.toPx())
            )
        }
        val t = r * 0.2f
        val tri = Path().apply {
            moveTo(c.x - t * 0.45f, c.y - t * 1.05f)
            lineTo(c.x + t * 1.05f, c.y)
            lineTo(c.x - t * 0.45f, c.y + t * 1.05f)
            close()
        }
        drawPath(tri, SP_GOLD)
    }
}
