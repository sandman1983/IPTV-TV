package com.example.iptvtv

import androidx.compose.foundation.border
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.shape.CircleShape as RealCircle
import androidx.compose.foundation.shape.RoundedCornerShape as RealRounded

// Tous les coins arrondis de l'app passent par ici : le thème Neon n'a que des angles droits.
// Ne pas importer androidx…RoundedCornerShape / CircleShape dans les autres fichiers (ces versions seraient ignorées).
private val SQUARE: Shape = RealRounded(0.dp)
private val SQUARE_DOT: Shape = RealRounded(0.dp)      // distinct : certains dessins reconnaissent « CircleShape »
// Caravage : chaque forme est tracée à la main (Hand.kt). seed : deux voisines avec un numéro différent n'ont pas la même main ;
// il ne sert à rien dans les autres thèmes.
fun RoundedCornerShape(size: Dp, seed: Int = 0): Shape = if (Th.tinted) SQUARE else if (Th.atelier) HandShape(size.value, 0, seed) else RealRounded(size)
fun RoundedCornerShape(percent: Int): Shape = if (Th.tinted) SQUARE else if (Th.atelier) HandShape(0f, percent, 0) else RealRounded(percent)
val CircleShape: Shape get() = if (Th.tinted) SQUARE_DOT else if (Th.atelier) HAND_ROUND else RealCircle
// Toujours rond, même dans Neon : ce qui se presse (boutons des lecteurs, du mini lecteur, lecture d'un enregistrement),
// les curseurs, REC, les rappels et les points du code. Une tuile se lit, un bouton se presse : comme sur une télécommande.
private val HAND_ROUND: Shape = HandShape(0f, 50, 0)
val Round: Shape get() = if (Th.atelier) HAND_ROUND else RealCircle
fun roundOf(seed: Int): Shape = if (Th.atelier) HandShape(0f, 50, seed) else RealCircle
// Bouton ou pastille avec du texte : bouts ronds dans Neon, coins d'origine dans les autres thèmes.
fun buttonSh(size: Dp): Shape = if (Th.tinted) Round else if (Th.atelier) HandShape(size.value, 0, 1) else RealRounded(size)
fun cornerR(r: Float, ry: Float = r): CornerRadius = if (Th.tinted) CornerRadius.Zero else CornerRadius(r, ry)

// Contour vif des panneaux et des boîtes (Neon) ; rien dans les autres thèmes.
fun Modifier.neonEdge(shape: Shape): Modifier = if (Th.tinted) this.border(1.dp, Th.sel, shape) else this
