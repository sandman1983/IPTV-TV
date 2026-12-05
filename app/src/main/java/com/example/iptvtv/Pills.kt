package com.example.iptvtv

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

// En-tête "barre de verre" (guide, replay) : les onglets sont dans une seule barre arrondie et translucide ;
// l'onglet choisi est une pastille pleine de la couleur du thème. Tout suit le thème (4 thèmes + contraste élevé).

private val PILL = RoundedCornerShape(20.dp)

// Fond plein de l'onglet choisi, et couleur du texte posé dessus (sombre sur une couleur claire, blanc sinon).
fun pillFill(): Color = if (Th.solidFocus) Th.focusBg else Th.sel
fun pillInk(): Color = if (Th.solidFocus) Th.focusText else if (Th.sel.luminance() > 0.45f) Color(0xFF111418) else Color.White

// Titre de l'écran avec le jour et l'heure en petit dessous.
@Composable
fun PillTitle(title: String, nowMs: Long) {
    Column {
        Text(title, color = Th.text, fontSize = 24.sp, fontWeight = FontWeight.ExtraBold, maxLines = 1, softWrap = false, lineHeight = 26.sp)
        Text(
            SimpleDateFormat("EEE d MMM · HH:mm", Locale.ENGLISH).format(Date(nowMs)),
            color = Th.sub, fontSize = 12.sp, maxLines = 1, softWrap = false
        )
    }
}

// La barre : fond translucide, fin liseré. Fondu à gauche / à droite SEULEMENT s'il reste des onglets cachés de ce côté
// (au bout de la liste, le dernier onglet est net).
@Composable
fun PillBar(modifier: Modifier = Modifier, fadeStart: Boolean = false, fadeEnd: Boolean = false, content: @Composable () -> Unit) {
    val fs by androidx.compose.animation.core.animateFloatAsState(if (fadeStart) 1f else 0f, label = "pillFadeS")
    val fe by androidx.compose.animation.core.animateFloatAsState(if (fadeEnd) 1f else 0f, label = "pillFadeE")
    Box(
        modifier.clip(RoundedCornerShape(24.dp))
            .background(Th.text.copy(alpha = 0.07f))
            .border(1.dp, Th.text.copy(alpha = 0.10f), RoundedCornerShape(24.dp))
            .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
            .drawWithContent {
                drawContent()
                if (fs > 0.01f || fe > 0.01f) {
                    val e = (48.dp.toPx() / size.width).coerceIn(0.01f, 0.3f)
                    drawRect(
                        Brush.horizontalGradient(
                            0f to Color.Black.copy(alpha = 1f - fs), e to Color.Black,
                            1f - e to Color.Black, 1f to Color.Black.copy(alpha = 1f - fe)
                        ),
                        blendMode = BlendMode.DstIn
                    )
                }
            }
            .padding(4.dp),
        contentAlignment = Alignment.CenterStart
    ) { content() }
}

// Un onglet. choisi = pastille pleine ; focus = cadre de la couleur du thème (sur la pastille pleine : cadre clair).
@Composable
fun PillTab(label: String, selected: Boolean, focused: Boolean, modifier: Modifier = Modifier) {
    val fill = pillFill()
    Box(
        modifier
            .graphicsLayer {
                // Légère lueur de la couleur du thème sous l'onglet choisi.
                if (selected) {
                    shadowElevation = 8.dp.toPx()
                    shape = PILL
                    clip = false
                    ambientShadowColor = fill
                    spotShadowColor = fill
                }
            }
            .clip(PILL)
            .background(if (selected) fill else if (focused) Th.selTint else Color.Transparent)
            .then(
                if (focused) Modifier.border(2.dp, if (!selected) Th.sel else if (Th.solidFocus) Th.focusText else Th.text, PILL) else Modifier
            )
            .padding(horizontal = 16.dp, vertical = 7.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            label,
            color = if (selected) pillInk() else if (focused) Th.sel else Th.text.copy(alpha = 0.82f),
            fontSize = 15.sp, maxLines = 1, softWrap = false,
            fontWeight = if (selected) FontWeight.ExtraBold else if (focused) FontWeight.Bold else FontWeight.Medium
        )
    }
}
