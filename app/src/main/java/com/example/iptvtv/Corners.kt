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
private val SQUARE = RealRounded(0.dp)
private val SQUARE_DOT = RealRounded(0.dp)      // distinct : certains dessins reconnaissent « CircleShape »
fun RoundedCornerShape(size: Dp): RealRounded = if (Th.tinted) SQUARE else RealRounded(size)
fun RoundedCornerShape(percent: Int): RealRounded = if (Th.tinted) SQUARE else RealRounded(percent)
val CircleShape: RealRounded get() = if (Th.tinted) SQUARE_DOT else RealCircle
fun cornerR(r: Float, ry: Float = r): CornerRadius = if (Th.tinted) CornerRadius.Zero else CornerRadius(r, ry)

// Contour vif des panneaux et des boîtes (Neon) ; rien dans les autres thèmes.
fun Modifier.neonEdge(shape: Shape): Modifier = if (Th.tinted) this.border(1.dp, Th.sel, shape) else this
