package com.example.iptvtv

import androidx.compose.foundation.lazy.LazyItemScope
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.compositionLocalOf

// Réglages en lignes simples : on les lit, on ne les choisit pas des yeux comme des chaînes. Pas de case autour de chaque
// réglage, seule la ligne choisie a son cadre ; un trait fin entre deux lignes du même groupe. Caravage garde ses cases.
val LocalLines = compositionLocalOf { false }

// Place d'une ligne dans sa liste (-1 : inconnue), pour savoir si celle du dessus est aussi un réglage ou un titre de groupe.
val LocalLineIx = compositionLocalOf { -1 }

// Trait au-dessus d'une ligne : seulement si la ligne du dessus est un réglage (pas un titre), et jamais contre le cadre de la sélection.
internal fun lineAbove(ix: Int, rows: Map<Int, Boolean>, focused: Int): Boolean =
    ix > 0 && rows[ix - 1] == true && focused != ix && focused != ix - 1

// Compte les éléments d'une liste au passage et donne sa place à chacun ; la liste elle-même ne change pas.
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
internal class LineScope(private val to: LazyListScope) : LazyListScope by to {
    private var n = 0
    override fun item(key: Any?, contentType: Any?, content: @Composable LazyItemScope.() -> Unit) {
        val at = n++
        to.item(key, contentType) { val s = this; CompositionLocalProvider(LocalLineIx provides at) { s.content() } }
    }
    override fun items(count: Int, key: ((index: Int) -> Any)?, contentType: (index: Int) -> Any?, itemContent: @Composable LazyItemScope.(index: Int) -> Unit) {
        val at = n
        n += count
        to.items(count, key, contentType) { i -> val s = this; CompositionLocalProvider(LocalLineIx provides at + i) { s.itemContent(i) } }
    }
}
