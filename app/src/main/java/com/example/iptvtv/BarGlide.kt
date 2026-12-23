package com.example.iptvtv

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.relocation.BringIntoViewResponder
import androidx.compose.foundation.relocation.bringIntoViewResponder
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onPlaced
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import kotlin.math.abs
import kotlin.math.exp

// Touche maintenue : une carte toutes les 0,2 s (football) ; rangées de cartes plus étroites : plus court, pour la même vitesse à l'écran. (Android répète la touche toutes les 0,05 s : la sélection partait loin devant la rangée.)

// Glissement des barres de catégories / chaînes (guide, replay, liste horizontale) : le même que la barre des compétitions du
// football (0,26 s). Compté en images affichées : une image lente juste après l'appui ne fait plus sauter la barre.
// pair : liste où une ligne sur deux est un titre (rangées du football).
class BarGlide(private val holdMs: Float = 200f, private val pair: Boolean = false) {
    val co = arrayOfNulls<LayoutCoordinates>(1)     // la barre, pour ownBarScroll
    private val sizes = HashMap<Int, Int>()         // largeur de chaque pastille déjà vue
    private var count = -1
    private var job: Job? = null
    private var chaseJob: Job? = null
    private var goal = 0
    private var vel = 0f                            // vitesse en cours, en px par ms
    private var held = false
    var heldLeft = false                            // Gauche maintenue (le texte des cartes qui arrivent reste visible)
        private set
    private var bumped = false
    private var lastKey = 0L

    // cards : rangée de cartes. Touche maintenue (ou appuis très rapprochés) : la rangée suit la sélection d'un mouvement continu,
    // au lieu de repartir de zéro à chaque carte.
    fun go(scope: CoroutineScope, st: LazyListState, t: Int, cards: Boolean = false) {
        goal = t
        if (cards && chaseJob?.isActive == true) return
        if (cards && (held || job?.isActive == true)) {
            job?.cancel()
            val j = scope.launch { chase(this, st) }
            job = j; chaseJob = j
            return
        }
        job?.cancel()
        vel = 0f
        job = scope.launch { run(this, st, t) }
    }

    // Gauche / Droite dans une rangée de cartes, avant le système. ix = carte choisie, end = dernière carte. Vrai = touche déjà traitée.
    // Bout de la rangée : petit rebond (une fois par appui). Début : touche maintenue = on s'arrête, un nouvel appui ouvre le menu.
    fun key(ev: KeyEvent, ix: Int, end: Int, onEnd: () -> Unit): Boolean {
        val right = ev.key == Key.DirectionRight
        if (ev.type != KeyEventType.KeyDown || (!right && ev.key != Key.DirectionLeft)) return false
        val now = ev.nativeKeyEvent.eventTime
        held = ev.nativeKeyEvent.repeatCount > 0
        heldLeft = held && !right
        if (!held) bumped = false
        if (right && ix >= 0 && ix >= end) {
            if (!bumped) { bumped = true; onEnd() }
            return true
        }
        if (!right && ix == 0 && held) return true
        if (held && now - lastKey < holdMs - 30f) return true
        lastKey = now
        return false
    }

    // Haut / Bas maintenus entre des rangées : on ne passe à la rangée suivante que quand la page a presque fini de bouger.
    // (Avant : la sélection changeait 20 fois par seconde et relançait le glissement à chaque fois : la page restait bloquée, puis sautait.)
    private var left = 0f                           // ce qu'il reste à parcourir, en rangées
    val holding get() = held
    val chasing get() = chaseJob?.isActive == true
    fun keyV(ev: KeyEvent): Boolean {
        if (ev.type != KeyEventType.KeyDown || (ev.key != Key.DirectionUp && ev.key != Key.DirectionDown)) return false
        held = ev.nativeKeyEvent.repeatCount > 0
        if (held && chasing && left > 0.55f) return true
        left = 1.5f
        return false
    }

    // Touche maintenue : la page suit la sélection d'un mouvement continu. Faux = appui simple, au glissement habituel de le faire.
    fun follow(scope: CoroutineScope, st: LazyListState, t: Int): Boolean {
        if (!held && !chasing) return false
        goal = t
        if (chasing) return true
        chaseJob = scope.launch {
            for (k in 0 until 8) {      // en montant, le système tente parfois son propre déplacement, qui arrête le nôtre : on reprend
                chase(this, st)
                if (st.firstVisibleItemIndex == goal && st.firstVisibleItemScrollOffset == 0) return@launch
                withFrameNanos { }
            }
            st.scrollToItem(goal)
        }
        return true
    }

    private fun sizeOf(i: Int, avg: Int): Int = sizes[i] ?: (if (pair) sizes.entries.firstOrNull { (it.key - i) % 2 == 0 }?.value else null) ?: avg

    // Distance jusqu'à la carte t (d'après les largeurs connues si elle n'est pas à l'écran).
    private fun dist(st: LazyListState, t: Int): Int {
        val li = st.layoutInfo
        if (li.totalItemsCount != count) { count = li.totalItemsCount; sizes.clear() }
        for (v in li.visibleItemsInfo) sizes[v.index] = v.size
        li.visibleItemsInfo.firstOrNull { it.index == t }?.let { return it.offset }
        val avg = if (sizes.isEmpty()) 0 else sizes.values.sum() / sizes.size
        val f = st.firstVisibleItemIndex
        val len = (minOf(t, f) until maxOf(t, f)).sumOf { i -> sizeOf(i, avg) + li.mainAxisItemSpacing }
        return (if (t > f) len else -len) - st.firstVisibleItemScrollOffset
    }

    // Vitesse constante tant que la touche est maintenue (celle des cartes), puis arrivée en douceur sur la dernière.
    private suspend fun chase(me: CoroutineScope, st: LazyListState) {
        try {
            st.scroll {
                var last = withFrameNanos { it }
                while (true) {
                    val n = withFrameNanos { it }
                    val dt = ((n - last) / 1_000_000f).coerceIn(0f, 34f)
                    last = n
                    val d = dist(st, goal).toFloat()
                    val a = abs(d)
                    if (a <= 1f) { if (a > 0f) scrollBy(d); break }
                    val li = st.layoutInfo
                    val one = if (pair) sizeOf(0, 0) + sizeOf(1, 0) else li.visibleItemsInfo.maxOfOrNull { it.size } ?: 0
                    val step = (one + li.mainAxisItemSpacing).coerceAtLeast(1).toFloat()
                    left = a / step
                    val top = step / holdMs * maxOf(1f, a / (step * 1.6f))     // en retard : elle accélère un peu
                    val want = minOf(top, maxOf(a * 0.02f, 0.06f)) * (if (d > 0f) 1f else -1f)
                    vel += (want - vel) * (1f - exp(-dt / 12f))
                    val mv = vel * dt
                    scrollBy(if (mv * d > 0f && abs(mv) > a) d else mv)
                    if ((d > 0f && !st.canScrollForward) || (d < 0f && !st.canScrollBackward)) break
                }
            }
        } catch (e: Exception) {
            if (!me.isActive) throw e
        }
        vel = 0f
    }

    // Amène la pastille t au début de la barre (ou va au bout de la barre).
    suspend fun run(me: CoroutineScope, st: LazyListState, t: Int) {
        for (k in 0 until 4) {
            var right = false
            withFrameNanos { }
            try {
                val li = st.layoutInfo
                if (li.totalItemsCount != count) { count = li.totalItemsCount; sizes.clear() }
                for (v in li.visibleItemsInfo) sizes[v.index] = v.size
                val seen = li.visibleItemsInfo.firstOrNull { it.index == t }
                // Pastille visée cachée à gauche : distance d'après les largeurs connues (moyenne pour une jamais vue).
                val d: Int? = if (seen != null) seen.offset - li.viewportStartOffset - li.beforeContentPadding
                    else if (t < st.firstVisibleItemIndex) {
                        val avg = if (sizes.isEmpty()) 0 else sizes.values.sum() / sizes.size
                        -st.firstVisibleItemScrollOffset - (t until st.firstVisibleItemIndex).sumOf { i -> (sizes[i] ?: avg) + li.mainAxisItemSpacing }
                    } else null
                right = d == null || d > 0
                if (d == null) st.animateScrollToItem(t)
                else if (d != 0) glide(st, d.toFloat(), 260f)
            } catch (e: Exception) {
                if (!me.isActive) throw e
            }
            // Arrivée, ou bout de la barre.
            if ((st.firstVisibleItemIndex == t && st.firstVisibleItemScrollOffset == 0) || (right && !st.canScrollForward)) return
        }
    }

    // Chaque image compte pour 1/60 s au plus ; part tout de suite, ralentit à l'arrivée.
    private suspend fun glide(st: LazyListState, dist: Float, ms: Float) = st.scroll {
        var last = withFrameNanos { it }
        var t = 0f
        var done = 0f
        while (t < ms) {
            val n = withFrameNanos { it }
            t += ((n - last) / 1_000_000f).coerceIn(0f, 17f)
            last = n
            val x = (t / ms).coerceAtMost(1f)
            val at = dist * (1f - (1f - x) * (1f - x))
            scrollBy(at - done)
            vel = (at - done) / 17f
            done = at
        }
    }
}

// Pastille d'une barre dont le défilement est géré par BarGlide : le système ne la fait plus défiler de son côté en même temps.
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun ownBarScroll(bar: BarGlide): Modifier {
    val me = remember { arrayOfNulls<LayoutCoordinates>(1) }
    val resp = remember(bar) {
        object : BringIntoViewResponder {
            override fun calculateRectForParent(localRect: Rect): Rect {
                val a = me[0]; val b = bar.co[0]
                if (a == null || b == null || !a.isAttached || !b.isAttached) return localRect
                val o = a.localPositionOf(b, Offset(2f, 2f))
                return Rect(o, Size(1f, 1f))
            }
            override suspend fun bringChildIntoView(localRect: () -> Rect?) {}
        }
    }
    return Modifier.onPlaced { me[0] = it }.then(Modifier.bringIntoViewResponder(resp))
}
