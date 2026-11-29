package com.example.iptvtv

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke

// Image fixe quand un programme n'a pas de vignette : même fond que l'écran des enregistrements
// (lueur dans le coin haut droit + anneaux fins en bas à droite), aux couleurs du thème. Ni logo ni symbole.
@Composable
@Suppress("UNUSED_PARAMETER")
fun ArtBg(glyph: Boolean = false, modifier: Modifier = Modifier.fillMaxSize()) {
    val a = Th.sel
    Box(
        modifier
            .background(Brush.verticalGradient(listOf(Color(0xFF0C0F16), Color(0xFF1B2232))))
            .drawBehind {
                val g = Offset(size.width * 0.92f, size.height * 0.12f)
                drawCircle(
                    Brush.radialGradient(listOf(a.copy(alpha = 0.34f), Color.Transparent), center = g, radius = size.width * 0.6f),
                    radius = size.width * 0.6f, center = g
                )
                val c = Offset(size.width * 0.96f, size.height * 1.02f)
                for (i in 1..3) {
                    drawCircle(a.copy(alpha = 0.40f - i * 0.08f), radius = size.height * (0.30f + i * 0.17f), center = c, style = Stroke(1.5f))
                }
            }
    )
}
