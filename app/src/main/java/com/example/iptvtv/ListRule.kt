package com.example.iptvtv

// Ligne à mettre en haut d'une liste de 9 lignes visibles (catégories et chaînes du panneau) quand la sélection va sur « to ».
object ListRule {
    const val ROWS = 9
    const val SHORT = 12

    // Liste longue : la sélection reste sur la 4e ligne et la liste défile dessous.
    // Liste courte (12 lignes au plus) : le cadre se déplace et la liste ne bouge que près du bord,
    // pour garder toujours visible la ligne d'avant et celle d'après. cur = ligne en haut en ce moment.
    fun top(to: Int, count: Int, cur: Int = 0): Int {
        val end = (count - ROWS).coerceAtLeast(0)
        val t = if (count > SHORT) to - 3 else cur.coerceIn(to - (ROWS - 2), to - 1)
        return t.coerceIn(0, end)
    }
}
