@file:OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class, androidx.compose.ui.ExperimentalComposeUiApi::class)

package com.example.iptvtv

import androidx.compose.ui.draw.drawBehind
import android.content.Intent
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.animateFloat
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.focusable
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.zIndex
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.media3.common.C
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.Tracks
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import coil.compose.AsyncImage
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.foundation.gestures.animateScrollBy
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

// ---------------------------------------------------------------------------
// Style "panneau latéral" : fond bleu dégradé, barre de sélection blanche
// ---------------------------------------------------------------------------
private val P_DARK: Color get() = Th.text
private val P_SUB: Color get() = Th.sub
private val P_SUB_DARK: Color get() = Th.sub

// Réglages en deux colonnes : la colonne des sections reste visible à gauche du contenu.
// items / head / focusId : utilisés aussi par les panneaux chaîne et catégorie (sections propres + en-tête).
// Touche Retour dans un panneau à deux côtés : du côté droit, elle ramène d'abord à la colonne de gauche (section ouverte) ;
// de la colonne, elle ferme. toNav : vrai si la sélection vient d'y aller.
class NavFoc {
    var inCol = false; set(v) { field = v; if (v) tried = false }
    var take: (() -> Boolean)? = null
    private var tried = false       // la colonne n'a pas pris la sélection au premier appui : le suivant ferme, jamais bloqué
    fun toNav(): Boolean {
        if (inCol || tried) { tried = false; return false }
        val ok = try { take?.invoke() == true } catch (e: Exception) { false }
        // La colonne prend souvent la sélection tout de suite, pendant l'appel : alors rien à retenir.
        tried = ok && !inCol
        return ok
    }
}
class SNav(
    val active: String, val focusNav: BooleanArray = booleanArrayOf(false),
    val items: List<Pair<String, String>> = SNAV_ITEMS,
    val head: (@Composable () -> Unit)? = null,
    val focusId: String? = null,
    val icons: Boolean = true,      // false : sections sans icône (ex. catégories)
    val focusGo: Boolean = false,   // true : la section s'ouvre quand on s'y pose (0,3 s), sans OK (réglages, audio & sous-titres)
    val foc: NavFoc? = null,
    val noGo: Set<String> = emptySet(), // sections qui font une action (Move, Delete...) : elles restent sur OK
    val go: (String) -> Unit
)
val LocalSNav = androidx.compose.runtime.compositionLocalOf<SNav?> { null }
val SNAV_ITEMS = listOf("sources" to "Sources", "guides" to "Guides (EPG)", "channels" to "Channels", "player" to "Player", "dvr" to "Recording", "display" to "Display", "remote" to "Remote control", "lock" to "Parental lock", "about" to "About")

// Petites icônes au trait des sections.
@Composable
private fun SNavIcon(id: String, col: Color) {
    androidx.compose.foundation.Canvas(Modifier.size(20.dp)) {
        val w = size.width
        val sw = 1.8.dp.toPx()
        val st = androidx.compose.ui.graphics.drawscope.Stroke(sw, cap = androidx.compose.ui.graphics.StrokeCap.Round)
        fun ln(x1: Float, y1: Float, x2: Float, y2: Float) =
            drawLine(col, androidx.compose.ui.geometry.Offset(w * x1, w * y1), androidx.compose.ui.geometry.Offset(w * x2, w * y2), sw, androidx.compose.ui.graphics.StrokeCap.Round)
        fun rr(x: Float, y: Float, rw: Float, rh: Float) = drawRoundRect(
            col, androidx.compose.ui.geometry.Offset(w * x, w * y), androidx.compose.ui.geometry.Size(w * rw, w * rh),
            cornerR(w * 0.1f), style = st
        )
        val c0 = androidx.compose.ui.geometry.Offset(w / 2f, w / 2f)
        when (id) {
            "sources" -> { ln(0.12f, 0.25f, 0.88f, 0.25f); ln(0.12f, 0.5f, 0.88f, 0.5f); ln(0.12f, 0.75f, 0.6f, 0.75f) }
            "guides" -> { rr(0.1f, 0.15f, 0.8f, 0.7f); ln(0.1f, 0.38f, 0.9f, 0.38f); ln(0.36f, 0.15f, 0.36f, 0.85f) }
            "channels" -> { rr(0.08f, 0.28f, 0.84f, 0.6f); ln(0.32f, 0.08f, 0.5f, 0.28f); ln(0.68f, 0.08f, 0.5f, 0.28f) }
            "player" -> {
                drawCircle(col, w * 0.42f, c0, style = st)
                val p = androidx.compose.ui.graphics.Path().apply { moveTo(w * 0.42f, w * 0.32f); lineTo(w * 0.7f, w * 0.5f); lineTo(w * 0.42f, w * 0.68f); close() }
                drawPath(p, col)
            }
            "dvr" -> { drawCircle(col, w * 0.42f, c0, style = st); drawCircle(col, w * 0.17f, c0) }
            "display" -> { rr(0.08f, 0.14f, 0.84f, 0.56f); ln(0.5f, 0.7f, 0.5f, 0.86f); ln(0.32f, 0.88f, 0.68f, 0.88f) }
            // Télécommande : boîtier allongé, croix de direction (rond) et deux touches.
            "remote" -> { rr(0.28f, 0.06f, 0.44f, 0.88f); drawCircle(col, w * 0.11f, androidx.compose.ui.geometry.Offset(w * 0.5f, w * 0.32f), style = st); ln(0.42f, 0.6f, 0.58f, 0.6f); ln(0.42f, 0.74f, 0.58f, 0.74f) }
            // Contrôle parental : cadenas.
            "lock" -> {
                rr(0.16f, 0.44f, 0.68f, 0.48f)
                drawArc(col, 180f, 180f, false, androidx.compose.ui.geometry.Offset(w * 0.3f, w * 0.08f), androidx.compose.ui.geometry.Size(w * 0.4f, w * 0.44f), style = st)
                ln(0.3f, 0.3f, 0.3f, 0.44f); ln(0.7f, 0.3f, 0.7f, 0.44f)
            }
            // Audio / sous-titres
            "audio" -> {
                val p = androidx.compose.ui.graphics.Path().apply { moveTo(w * 0.12f, w * 0.38f); lineTo(w * 0.3f, w * 0.38f); lineTo(w * 0.52f, w * 0.18f); lineTo(w * 0.52f, w * 0.82f); lineTo(w * 0.3f, w * 0.62f); lineTo(w * 0.12f, w * 0.62f); close() }
                drawPath(p, col, style = st)
                drawArc(col, -45f, 90f, false, androidx.compose.ui.geometry.Offset(w * 0.46f, w * 0.3f), androidx.compose.ui.geometry.Size(w * 0.4f, w * 0.4f), style = st)
            }
            "pic" -> {
                // Format d'image : un écran avec deux coins « agrandir » (comme l'icône Zoom / Aspect ratio des lecteurs).
                rr(0.06f, 0.2f, 0.88f, 0.6f)
                ln(0.2f, 0.34f, 0.36f, 0.34f); ln(0.2f, 0.34f, 0.2f, 0.46f)
                ln(0.8f, 0.66f, 0.64f, 0.66f); ln(0.8f, 0.66f, 0.8f, 0.54f)
            }
            // Timeshift : pause et retour en arrière.
            // Minuterie de sommeil : un croissant de lune.
            "sleep" -> {
                val p = androidx.compose.ui.graphics.Path().apply { addOval(androidx.compose.ui.geometry.Rect(w * 0.10f, w * 0.08f, w * 0.94f, w * 0.92f)) }
                val q = androidx.compose.ui.graphics.Path().apply { addOval(androidx.compose.ui.geometry.Rect(w * 0.38f, -w * 0.06f, w * 1.14f, w * 0.70f)) }
                drawPath(androidx.compose.ui.graphics.Path().apply { op(p, q, androidx.compose.ui.graphics.PathOperation.Difference) }, col, style = st)
            }
            "shift" -> {
                drawCircle(col, w * 0.42f, c0, style = st)
                ln(0.41f, 0.34f, 0.41f, 0.66f); ln(0.59f, 0.34f, 0.59f, 0.66f)
            }
            "style" -> {
                ln(0.08f, 0.84f, 0.32f, 0.16f); ln(0.32f, 0.16f, 0.56f, 0.84f); ln(0.18f, 0.58f, 0.46f, 0.58f)
                ln(0.62f, 0.38f, 0.94f, 0.38f); ln(0.78f, 0.38f, 0.78f, 0.84f)
            }
            "subs" -> { rr(0.08f, 0.2f, 0.84f, 0.6f); ln(0.22f, 0.44f, 0.5f, 0.44f); ln(0.58f, 0.44f, 0.78f, 0.44f); ln(0.22f, 0.6f, 0.4f, 0.6f); ln(0.48f, 0.6f, 0.78f, 0.6f) }
            // Panneaux chaîne / catégorie
            "find" -> { drawCircle(col, w * 0.28f, androidx.compose.ui.geometry.Offset(w * 0.42f, w * 0.42f), style = st); ln(0.62f, 0.62f, 0.88f, 0.88f) }
            "edit" -> { ln(0.2f, 0.8f, 0.76f, 0.24f); ln(0.12f, 0.88f, 0.2f, 0.8f); ln(0.66f, 0.14f, 0.86f, 0.34f); ln(0.14f, 0.92f, 0.9f, 0.92f) }
            "cat" -> { rr(0.08f, 0.3f, 0.84f, 0.56f); ln(0.08f, 0.16f, 0.4f, 0.16f); ln(0.4f, 0.16f, 0.48f, 0.3f) }
            "move" -> { ln(0.34f, 0.12f, 0.34f, 0.88f); ln(0.18f, 0.3f, 0.34f, 0.12f); ln(0.5f, 0.3f, 0.34f, 0.12f); ln(0.66f, 0.12f, 0.66f, 0.88f); ln(0.5f, 0.7f, 0.66f, 0.88f); ln(0.82f, 0.7f, 0.66f, 0.88f) }
            "vis" -> {
                drawOval(col, androidx.compose.ui.geometry.Offset(w * 0.08f, w * 0.28f), androidx.compose.ui.geometry.Size(w * 0.84f, w * 0.44f), style = st)
                drawCircle(col, w * 0.11f, c0)
            }
            "newcat" -> { rr(0.1f, 0.1f, 0.8f, 0.8f); ln(0.5f, 0.3f, 0.5f, 0.7f); ln(0.3f, 0.5f, 0.7f, 0.5f) }
            "country" -> {
                drawCircle(col, w * 0.42f, c0, style = st); ln(0.08f, 0.5f, 0.92f, 0.5f)
                drawOval(col, androidx.compose.ui.geometry.Offset(w * 0.31f, w * 0.08f), androidx.compose.ui.geometry.Size(w * 0.38f, w * 0.84f), style = st)
            }
            "del" -> { ln(0.12f, 0.24f, 0.88f, 0.24f); ln(0.38f, 0.24f, 0.42f, 0.1f); ln(0.42f, 0.1f, 0.58f, 0.1f); ln(0.58f, 0.1f, 0.62f, 0.24f); rr(0.22f, 0.24f, 0.56f, 0.66f); ln(0.42f, 0.4f, 0.42f, 0.74f); ln(0.58f, 0.4f, 0.58f, 0.74f) }
            else -> { drawCircle(col, w * 0.42f, c0, style = st); ln(0.5f, 0.46f, 0.5f, 0.7f); drawCircle(col, sw * 0.7f, androidx.compose.ui.geometry.Offset(w * 0.5f, w * 0.31f)) }
        }
    }
}

// Icônes au trait des outils (Move, Show / Hide), choisies d'après le libellé.
@Composable
private fun ToolIcon(label: String, col: Color) {
    androidx.compose.foundation.Canvas(Modifier.size(20.dp)) {
        val w = size.width
        val sw = 1.8.dp.toPx()
        val st = androidx.compose.ui.graphics.drawscope.Stroke(sw, cap = androidx.compose.ui.graphics.StrokeCap.Round)
        fun ln(x1: Float, y1: Float, x2: Float, y2: Float) =
            drawLine(col, androidx.compose.ui.geometry.Offset(w * x1, w * y1), androidx.compose.ui.geometry.Offset(w * x2, w * y2), sw, androidx.compose.ui.graphics.StrokeCap.Round)
        fun rr(x: Float, y: Float, rw: Float, rh: Float) = drawRoundRect(
            col, androidx.compose.ui.geometry.Offset(w * x, w * y), androidx.compose.ui.geometry.Size(w * rw, w * rh),
            cornerR(w * 0.1f), style = st
        )
        fun up(y0: Float, y1: Float) { ln(0.5f, y1, 0.5f, y0); ln(0.28f, y0 + 0.22f, 0.5f, y0); ln(0.72f, y0 + 0.22f, 0.5f, y0) }
        fun down(y0: Float, y1: Float) { ln(0.5f, y0, 0.5f, y1); ln(0.28f, y1 - 0.22f, 0.5f, y1); ln(0.72f, y1 - 0.22f, 0.5f, y1) }
        fun eye() {
            drawOval(col, androidx.compose.ui.geometry.Offset(w * 0.08f, w * 0.28f), androidx.compose.ui.geometry.Size(w * 0.84f, w * 0.44f), style = st)
            drawCircle(col, w * 0.11f, androidx.compose.ui.geometry.Offset(w * 0.5f, w * 0.5f))
        }
        val l = label.lowercase()
        when {
            l.startsWith("place") -> { ln(0.1f, 0.16f, 0.9f, 0.16f); ln(0.1f, 0.84f, 0.9f, 0.84f); ln(0.12f, 0.5f, 0.8f, 0.5f); ln(0.6f, 0.34f, 0.8f, 0.5f); ln(0.6f, 0.66f, 0.8f, 0.5f) }
            l == "move up" -> up(0.14f, 0.86f)
            l == "move down" -> down(0.14f, 0.86f)
            l == "to top" -> { ln(0.18f, 0.12f, 0.82f, 0.12f); up(0.3f, 0.9f) }
            l == "to bottom" -> { ln(0.18f, 0.88f, 0.82f, 0.88f); down(0.1f, 0.7f) }
            l.startsWith("to category") -> { rr(0.08f, 0.3f, 0.84f, 0.56f); ln(0.08f, 0.16f, 0.4f, 0.16f); ln(0.4f, 0.16f, 0.48f, 0.3f) }
            l.startsWith("hide") -> { eye(); ln(0.14f, 0.86f, 0.86f, 0.14f) }
            l.startsWith("show") -> eye()
            l.startsWith("search") -> { drawCircle(col, w * 0.28f, androidx.compose.ui.geometry.Offset(w * 0.42f, w * 0.42f), style = st); ln(0.62f, 0.62f, 0.88f, 0.88f) }
            l.startsWith("reset") -> {
                drawArc(col, -60f, 290f, false, androidx.compose.ui.geometry.Offset(w * 0.16f, w * 0.16f), androidx.compose.ui.geometry.Size(w * 0.68f, w * 0.68f), style = st)
                ln(0.67f, 0.2f, 0.72f, 0.4f); ln(0.67f, 0.2f, 0.48f, 0.26f)
            }
            l.startsWith("select") -> { rr(0.12f, 0.12f, 0.76f, 0.76f); ln(0.3f, 0.52f, 0.45f, 0.66f); ln(0.45f, 0.66f, 0.72f, 0.36f) }
            l.startsWith("clear") -> { rr(0.12f, 0.12f, 0.76f, 0.76f); ln(0.36f, 0.36f, 0.64f, 0.64f); ln(0.64f, 0.36f, 0.36f, 0.64f) }
            else -> drawCircle(col, w * 0.12f, androidx.compose.ui.geometry.Offset(w * 0.5f, w * 0.5f))
        }
    }
}

// Une section de la colonne de gauche : même sélection que les listes (blanche + cadre verre en Contraste élevé).
@OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
@Composable
private fun SNavItem(id: String, label: String, active: Boolean, focusMe: BooleanArray? = null, icon: Boolean = true, onFocusGo: (() -> Unit)? = null, ext: FocusRequester? = null, onFocused: (() -> Unit)? = null, mark: Boolean = active, onClick: () -> Unit) {
    var f by remember { mutableStateOf(false) }
    val own = remember { FocusRequester() }
    val fr = ext ?: own
    val goScope = rememberCoroutineScope()
    val goJob = remember { arrayOfNulls<kotlinx.coroutines.Job>(1) }
    // À l'ouverture des réglages : le focus va sur la section (colonne de gauche), pas dans la liste.
    if (focusMe != null && focusMe[0]) {
        LaunchedEffect(Unit) {
            // Quelques essais : la fenêtre du panneau n'est pas toujours prête au premier coup.
            for (k in 0 until 6) {
                delay(60)
                if (!focusMe[0] || PInputHold.on) break
                try { fr.requestFocus(); focusMe[0] = false } catch (e: Exception) { }
            }
            focusMe[0] = false
        }
    }
    Row(
        Modifier.fillMaxWidth().padding(vertical = 2.dp).height(44.dp).clip(RoundedCornerShape(9.dp))
            .background(if (f) (if (Th.solidFocus) Th.focusBg else if (Th.light) Color(0x14000000) else Th.lift(0x22)) else Color.Transparent)
            .then(if (f) Modifier.glassFrame(RoundedCornerShape(9.dp), width = 2.dp) else Modifier)
            .focusRequester(fr)
            .onFocusChanged {
                f = it.isFocused
                goJob[0]?.cancel()
                if (it.isFocused) onFocused?.invoke()
                if (it.isFocused && !active && onFocusGo != null) goJob[0] = goScope.launch { delay(300); onFocusGo() }
            }
            .onPreviewKeyEvent { holdGuard(it) }
            .clickable { onClick() }
            .padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        val ink = if (f) (if (Th.solidFocus) Th.focusText else Th.text) else if (mark) Th.text else Th.sub
        if (icon) {
            SNavIcon(id, ink)
            Spacer(Modifier.width(12.dp))
        }
        Text(
            trNav(label), color = ink,
            fontSize = 15.sp, fontWeight = if (active || f) FontWeight.Bold else FontWeight.Medium, maxLines = 1,
            overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f)
        )
        // Petite barre dorée : la section ouverte (sans fond : seule la sélection a un fond)
        if (mark) Box(Modifier.width(4.dp).height(18.dp).clip(RoundedCornerShape(2.dp)).background(if (f && Th.solidFocus) Th.focusText else Th.sel))
    }
}

// Panneaux d'édition (chaîne, catégorie, enregistrement) : même mise en page que les réglages,
// la colonne de gauche montre ce qu'on modifie (carte) et, sur certaines pages, les outils.
val LocalSideTool = androidx.compose.runtime.compositionLocalOf { false }
class PSide(val label: String, val keepCard: Boolean = false, val card: @Composable (compact: Boolean) -> Unit)
val LocalPSide = androidx.compose.runtime.compositionLocalOf<PSide?> { null }

// Carte de la chaîne : logo dans son bloc sombre, nom, catégorie, puis le programme en cours.
@Composable
fun ChanSideCard(e: Channel, now: Prog?, compact: Boolean) {
    Column(Modifier.fillMaxWidth().padding(start = 6.dp)) {
        // Logo seul (sans bloc de fond), puis nom et catégorie.
        if (e.icon.isNotBlank()) AsyncImage(
            model = e.icon, contentDescription = null, modifier = Modifier.size(84.dp, 52.dp).logoPlate(),
            contentScale = ContentScale.Fit, alignment = Alignment.CenterStart, colorFilter = invFilter(e.invert)
        )
        Text(niceName(e.name), color = Th.text, fontSize = 16.sp, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 10.dp))
        Text(e.cat, color = Th.sub, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

// En-tête simple (titre jaune) pour la colonne de gauche.
@Composable
fun PanelHead(t: String) {
    Text(tr(t), color = Th.sel, fontSize = 20.sp, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis)
}

// Carte d'un enregistrement de la liste : image, chaîne, horaire, état.
@Composable
fun RecItemCard(r: Rec) {
    Column(Modifier.fillMaxWidth().padding(start = 6.dp)) {
        Box(Modifier.fillMaxWidth().aspectRatio(16f / 9f).clip(RoundedCornerShape(8.dp))) {
            if (r.thumb.isNotBlank()) ProgPic(r.thumb, Modifier.fillMaxSize()) { ArtBg(logo = r.logo, title = r.title) }
            else ArtBg(logo = r.logo, title = r.title)
        }
        Text(r.title, color = Th.text, fontSize = 15.sp, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 10.dp))
        Row(Modifier.padding(top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            if (r.logo.isNotBlank()) {
                AsyncImage(model = r.logo, contentDescription = null, modifier = Modifier.size(34.dp, 22.dp), contentScale = ContentScale.Fit)
                Spacer(Modifier.width(8.dp))
            }
            Text(niceName(r.chName), color = Th.sub, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        val day = SimpleDateFormat("EEE d MMM", Lang.loc).format(Date(r.start))
        Text("$day · " + hm(r.start) + " – " + hm(r.stop), color = Th.sub, fontSize = 12.sp, maxLines = 1, modifier = Modifier.padding(top = 4.dp))
        val badge = when {
            r.state == "recording" -> "REC" to Color(0xFFE53935)
            r.state == "failed" -> "FAILED" to Color(0xFFE53935)
            r.state == "scheduled" && r.kind == "rec" -> "SCHEDULED" to Th.sel
            r.state == "scheduled" -> "REMINDER" to Th.sel
            else -> null
        }
        if (badge != null) Row(Modifier.padding(top = 8.dp)) { SideBadge(badge.first, badge.second) }
    }
}

// En-tête du panneau chaîne : petit picon à côté du nom, catégorie en dessous (atténuée).
@Composable
fun ChanHead(e: Channel) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        if (e.icon.isNotBlank()) {
            AsyncImage(
                model = e.icon, contentDescription = null, modifier = Modifier.size(44.dp, 30.dp).logoPlate(),
                contentScale = ContentScale.Fit, colorFilter = invFilter(e.invert)
            )
            Spacer(Modifier.width(10.dp))
        }
        Column(Modifier.weight(1f)) {
            Text(niceName(e.name), color = Th.text, fontSize = 17.sp, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(e.cat, color = Th.sub, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

// Menu d'un programme (Enregistrer / Série / Rappel / Regarder) : une seule version pour le guide,
// la liste des chaînes et la recherche. onDone reçoit le message à afficher (le guide en fait un petit avis).
@Composable
fun DvrMenu(
    ch: Channel, p: Prog, recs: List<Rec>, remOn: Boolean, nowMs: Long,
    onDvr: (Channel, Prog, String) -> Unit,
    onWatch: () -> Unit, onClose: () -> Unit, onDone: (String) -> Unit = {}, onVod: (() -> Unit)? = null
) {
    val hasRec = recs.any { it.id == "${ch.id}_${p.start}_rec" && (it.state == "scheduled" || it.state == "recording") }
    val hasRem = recs.any { it.id == "${ch.id}_${p.start}_rem" && it.state == "scheduled" }
    val isOn = recs.any { it.id == "${ch.id}_${p.start}_rec" && it.state == "recording" }
    val live = p.start <= nowMs && nowMs < p.stop
    PanelDialog(own(p.title), onClose, actions = { PButton("Close", onClose) }, side = PSide("Record") { _ -> RecSideCard(ch, p, hasRec, hasRem) }) {
        // En cours : regarder d'abord.
        if (live) item { PItem("Watch now", "", { onWatch() }, autoFocus = true, leading = { f -> VMenuIcon("play", f) }) }
        // À venir mais déjà dans le VOD (comme Sky « disponible maintenant ») : pas besoin d'attendre la diffusion.
        if (!live && onVod != null) item { PItem("Watch now in your VOD", "Already available, no need to wait", { onVod() }, autoFocus = true, leading = { f -> VMenuIcon("play", f) }) }
        // À venir : le rappel d'abord (le plus courant en zappant), puis l'enregistrement.
        val remind = remOn && !live
        if (remind) item {
            PItem(
                if (hasRem) "Remove reminder" else "Set reminder", if (hasRem) "" else "A notice appears just before it starts",
                { onDvr(ch, p, if (hasRem) "unrem" else "rem"); onClose() },
                autoFocus = onVod == null, leading = { f -> VMenuIcon(if (hasRem) "unbell" else "bell", f) }
            )
        }
        item {
            PItem(
                if (isOn) "Stop recording" else if (hasRec) "Cancel recording" else "Record",
                if (isOn) "What is already recorded is kept" else if (hasRec) "" else if (live) "Starts now" else "Recorded automatically at start time",
                { onDvr(ch, p, if (hasRec) "unrec" else "rec"); onDone(tr(if (isOn) "Recording stopped" else if (hasRec) "Removed schedule" else "Scheduled recording")); onClose() },
                autoFocus = !live && !remind && onVod == null, leading = { f -> VMenuIcon(if (isOn) "stop" else if (hasRec) "unrec" else "rec", f) }
            )
        }
        item {
            val on = SeriesState.keys.contains(seriesKey(ch.id, p.title))
            PItem(
                if (on) "Stop series recording" else "Record series",
                if (on) "" else "All future episodes of this title on this channel",
                { onDvr(ch, p, if (on) "unseries" else "series"); onClose() },
                leading = { f -> VMenuIcon(if (on) "unseries" else "series", f) }
            )
        }
        if (!live) item { PItem("Watch channel", "", { onWatch() }, leading = { f -> VMenuIcon("tv", f) }) }
    }
}

// Carte "Find better picture" : l'image actuelle (ou le fond par défaut) et le titre du programme.
@Composable
fun PicSideCard(title: String, current: String?) {
    Column(Modifier.fillMaxWidth().padding(start = 6.dp)) {
        // Seulement le titre du programme (pas d'aperçu de l'image).
        Text(title, color = Th.text, fontSize = 16.sp, fontWeight = FontWeight.Bold, maxLines = 3, overflow = TextOverflow.Ellipsis)
    }
}

// Carte de la catégorie : nom, pays (globe), nombre de chaînes.
@Composable
fun CatSideCard(name: String, country: String, total: Int, hidden: Int) {
    Column(Modifier.fillMaxWidth().padding(start = 6.dp)) {
        Text(name, color = Th.text, fontSize = 17.sp, fontWeight = FontWeight.Bold, maxLines = 3, overflow = TextOverflow.Ellipsis)
        Row(Modifier.padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            GlobeIcon(Th.sub, Modifier.size(14.dp))
            Spacer(Modifier.width(6.dp))
            Text(tr(country), color = Th.sub, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Text(
            tr("$total channel" + (if (total == 1) "" else "s") + (if (hidden > 0) " · $hidden hidden" else "")),
            color = Th.sub, fontSize = 13.sp, maxLines = 1, modifier = Modifier.padding(top = 4.dp)
        )
    }
}

// Chaînes en cours d'enregistrement : lues par la même étiquette « ● REC » partout (bandeau, listes, guide, accueil).
object RecNow { var ids by mutableStateOf(emptySet<Int>()) }

// Enregistrement EN COURS : un point ET un mot, reconnus sans dépendre de la couleur. Le point bat doucement
// (ça se passe maintenant), le mot ne bouge pas. Seulement programmé : RecRing, un anneau vide et immobile.
@Composable
fun RecTag(modifier: Modifier = Modifier) {
    val tr = androidx.compose.animation.core.rememberInfiniteTransition(label = "rec")
    val a = tr.animateFloat(1f, 0.2f, androidx.compose.animation.core.infiniteRepeatable(androidx.compose.animation.core.tween(1200), androidx.compose.animation.core.RepeatMode.Reverse), label = "recA")
    Row(
        // Caravage : crayon rouge sur fond sombre ; ailleurs, pastille rouge.
        modifier.clip(buttonSh(5.dp)).then(if (Th.atelier) Modifier.background(Color(0xF0000000)).pencilEdge(buttonSh(5.dp), 1f, Color(0xFFE05A44), 1.4.dp) else Modifier.background(Color(0xFFC4302B))).padding(horizontal = 6.dp, vertical = 1.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        // Lu au dessin seulement : rien d'autre n'est refait à chaque image.
        Box(Modifier.size(5.dp).graphicsLayer { alpha = a.value }.clip(Round).background(if (Th.atelier) Color(0xFFFF6A52) else Color.White))
        Spacer(Modifier.width(4.dp))
        Text("REC", color = Color.White, fontSize = 10.sp, lineHeight = 12.sp, fontWeight = FontWeight.Bold, maxLines = 1, softWrap = false)
    }
}

// Enregistrement programmé (pas commencé). onLight : posé sur une ligne choisie claire.
@Composable
fun RecRing(modifier: Modifier = Modifier, onLight: Boolean = false) {
    val c = if (onLight || Th.white) Color(0xFFC4302B) else Color(0xFFFF6A64)
    Box(modifier.size(10.dp).then(if (Th.atelier) Modifier.pencilEdge(Round, 1f, c, 2.dp) else Modifier.border(2.dp, c, Round)))
}
// L'un ou l'autre, selon que cette chaîne enregistre ce programme en ce moment.
@Composable
fun RecMark(chId: Int, p: Prog, modifier: Modifier = Modifier, onLight: Boolean = false) {
    val now = System.currentTimeMillis()
    if (chId in RecNow.ids && p.start <= now && now < p.stop) RecTag(modifier) else RecRing(modifier, onLight)
}

// Carte de l'enregistrement : image, chaîne, horaire, état REC / SCHEDULED / REMINDER.
@Composable
fun RecSideCard(ch: Channel, p: Prog, rec: Boolean, rem: Boolean) {
    Column(Modifier.fillMaxWidth().padding(start = 6.dp)) {
        Box(Modifier.fillMaxWidth().aspectRatio(16f / 9f).clip(RoundedCornerShape(8.dp))) {
            if (p.icon.isNotBlank()) ProgPic(p.icon, Modifier.fillMaxSize()) { ArtBg(logo = ch.icon, cat = p.cat, title = p.title) }
            else ArtBg(logo = ch.icon, cat = p.cat, title = p.title)
        }
        Row(Modifier.padding(top = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            if (ch.icon.isNotBlank()) {
                AsyncImage(
                    model = ch.icon, contentDescription = null, modifier = Modifier.size(38.dp, 26.dp).logoPlate(),
                    contentScale = ContentScale.Fit, colorFilter = invFilter(ch.invert)
                )
                Spacer(Modifier.width(8.dp))
            }
            Text(niceName(ch.name), color = Th.text, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        val day = SimpleDateFormat("EEE d MMM", Lang.loc).format(Date(p.start))
        Text("$day · " + hm(p.start) + " – " + hm(p.stop), color = Th.sub, fontSize = 12.sp, maxLines = 1, modifier = Modifier.padding(top = 6.dp))
        if (rec || rem) Row(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            if (rec) { if (ch.id in RecNow.ids && p.start <= System.currentTimeMillis() && System.currentTimeMillis() < p.stop) SideBadge("REC", Color(0xFFE53935)) else SideBadge("SCHEDULED", Th.sel) }
            if (rem) SideBadge("REMINDER", Th.sel)
        }
    }
}

@Composable
private fun SideBadge(t: String, c: Color) {
    Row(
        Modifier.clip(buttonSh(5.dp)).softEdge(buttonSh(5.dp), c).padding(horizontal = 7.dp, vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(Modifier.size(6.dp).clip(Round).background(c))
        Spacer(Modifier.width(5.dp))
        Text(tr(t), color = Th.text, fontSize = 11.sp, fontWeight = FontWeight.Bold, maxLines = 1)
    }
}

// Position de la liste du panneau : permet de garder l'élément sélectionné entièrement visible (hors fondu).
class ActScope(val req: FocusRequester) { var used = false }
val LocalActScope = androidx.compose.runtime.compositionLocalOf<ActScope?> { null }
class PanelList(val state: androidx.compose.foundation.lazy.LazyListState) {
    var top = 0f; var bottom = 0f
    // Entrée dans la liste depuis la colonne de gauche : l'élément quitté, sinon l'élément de départ (chaîne en cours, 1er…), jamais le plus proche.
    var last: FocusRequester? = null
    var auto: FocusRequester? = null
    // Le focus automatique (chaîne en cours, élément mémorisé) ne se fait qu'une fois, à l'ouverture de la page.
    // Avant : un élément qui revenait à l'écran en défilant (ou une chaîne supprimée du même nom) reprenait le focus.
    var autoDone = false
    // Sélection sur les outils (Move up, Move down…), page déjà ouverte : une ligne qui revient à l'écran ne la prend jamais.
    // (Avant : en remontant une chaîne, la ligne de départ réapparaissait et volait la sélection ; l'appui suivant la cochait.)
    var opened = false
    var onTools = false
    // Hauteur d'une ligne normale (la plus petite vue) : la règle de la 4e ligne ne change pas sur une ligne plus haute
    // (ex. chaînes supprimées, sur deux lignes) -> plus de petit retour en arrière de la liste.
    var rowH = 0f
    // Position des éléments à l'écran : à défaut, on entre sur le premier élément visible (en haut).
    val tops = HashMap<FocusRequester, Float>()
    fun entry(): FocusRequester? = last ?: auto ?: tops.entries.filter { it.value >= top - 2f }.minByOrNull { it.value }?.key
    var fadePx = 0f
    // Cadre fixe (comme Sky / TiviMate) : sur la 4e ligne, la liste avance d'une ligne d'un coup avec la sélection
    // (le cadre ne bouge pas), puis seuls les textes glissent dans leurs lignes jusqu'à leur place.
    val slide = androidx.compose.animation.core.Animatable(0f)
    var scope: kotlinx.coroutines.CoroutineScope? = null
    private var slideJob: kotlinx.coroutines.Job? = null
    fun startSlide(from: Float, repeat: Boolean) {
        val sc = scope ?: return
        slideJob?.cancel()
        slideJob = sc.launch {
            try {
                slide.snapTo(from)
                slide.animateTo(0f, androidx.compose.animation.core.tween(if (repeat) 110 else 190, easing = androidx.compose.animation.core.FastOutSlowInEasing))
            } catch (e: Exception) {
                if (e !is kotlinx.coroutines.CancellationException) slide.snapTo(0f)
            }
        }
    }
    // Glissement doux de toute la liste (pages LocalGlide), le même que le guide : compté en images affichées (17 ms au plus chacune).
    // Un seul mouvement : la liste suit la ligne choisie jusqu'à la 4e ligne, en regardant à chaque image où elle est vraiment.
    // (Avant : on additionnait des distances ; lignes de hauteurs différentes = la sélection partait devant, touchait le bord,
    // et le système faisait sauter la liste.) Le défilement du système est neutralisé (ownBarScroll).
    var glide = false
    val bar = BarGlide()                 // seulement pour ownBarScroll : la place de la liste
    private var aimIdx = -1              // élément choisi, et place de la ligne dans cet élément
    private var aimIn = 0f
    private var held = false
    private var lastKey = 0L
    private var ease = 1f                // appui simple : part du trajet qui reste (1 -> 0)
    private var glideJob: kotlinx.coroutines.Job? = null
    val gliding get() = glideJob?.isActive == true
    // Distance entre la ligne choisie et la 4e ligne.
    private fun dist(): Float {
        val li = state.layoutInfo
        val v = li.visibleItemsInfo.firstOrNull { it.index == aimIdx }
            ?: return if (aimIdx < state.firstVisibleItemIndex) -2f * rowH else 2f * rowH
        return v.offset - li.viewportStartOffset + aimIn - 3f * rowH
    }
    private fun atEnd(d: Float) = if (d > 0f) !state.canScrollForward else !state.canScrollBackward
    // Touche Haut / Bas. Vrai = trop tôt : maintenue, la sélection avance d'une ligne toutes les 0,1 s et attend la liste.
    fun wait(time: Long, repeat: Boolean): Boolean {
        held = repeat
        if (repeat) {
            if (time - lastKey < 70L) return true
            val d = dist()
            if (gliding && kotlin.math.abs(d) > 1.3f * rowH && !atEnd(d)) return true
        }
        lastKey = time
        return false
    }
    // Nouvelle ligne choisie ; y = sa place dans la liste.
    fun aim(y: Float) {
        val sc = scope ?: return
        if (rowH <= 0f) return
        val li = state.layoutInfo
        val v = li.visibleItemsInfo.lastOrNull { it.offset - li.viewportStartOffset <= y + 1f } ?: li.visibleItemsInfo.firstOrNull() ?: return
        aimIdx = v.index
        aimIn = y - (v.offset - li.viewportStartOffset)
        ease = 1f
        if (gliding) return              // déjà en route : elle ira jusqu'à cette ligne
        glideJob = sc.launch {
            var last = androidx.compose.runtime.withFrameNanos { it }
            var t = 0f
            var v0 = 0f
            while (true) {
                val n = androidx.compose.runtime.withFrameNanos { it }
                val ms = (n - last) / 1_000_000f
                last = n
                val d = dist()
                val a = kotlin.math.abs(d)
                if (a < 1f || atEnd(d)) break
                if (held) {
                    // Touche maintenue : vitesse constante, puis arrivée en douceur ; en retard, elle accélère un peu.
                    val dt = ms.coerceIn(0f, 34f)
                    val fast = rowH / 100f * maxOf(1f, a / (rowH * 1.1f))
                    val want = minOf(fast, maxOf(a * 0.02f, 0.06f)) * (if (d > 0f) 1f else -1f)
                    v0 += (want - v0) * (1f - kotlin.math.exp(-dt / 12f))
                    val mv = v0 * dt
                    state.dispatchRawDelta(if (mv * d > 0f && kotlin.math.abs(mv) > a) d else mv)
                    ease = 1f
                } else {
                    // Appui simple : 0,25 s, part tout de suite et ralentit à l'arrivée.
                    if (ease >= 1f) t = 0f
                    t += ms.coerceIn(0f, 17f)
                    val k = (1f - t / 250f).coerceAtLeast(0f)
                    state.dispatchRawDelta(d * (1f - (k * k) / (ease * ease)))
                    ease = if (k <= 0f) 1f else k
                    v0 = 0f
                }
            }
        }
    }
    // ---- Ordre changé (Move up / Move down) : comme Google TV, l'élément déplacé ne quitte pas sa ligne et les autres glissent autour.
    // On retient où chaque ligne était à l'écran ; après le changement, elle part de là et va à sa nouvelle place (0,13 s).
    private var phase by mutableStateOf(0)       // 0 = rien, 1 = nouvel ordre en attente (tout reste en place), 2 = en mouvement
    private var left by mutableStateOf(0f)       // part du trajet qui reste
    private val from = HashMap<Any, Float>()
    private val dest = HashMap<Any, Float>()
    // Décalage à donner à une ligne pour qu'elle soit dessinée au bon endroit.
    fun shift(key: Any): Float {
        val p = phase
        if (p == 0) return 0f
        val f = from[key] ?: return 0f
        val now = state.layoutInfo.visibleItemsInfo.firstOrNull { it.key == key }?.offset ?: return 0f
        if (p == 1) return f - now
        val t = dest[key] ?: return 0f
        return f + (t - f) * (1f - left) - now
    }
    // Ligne croisée par l'élément déplacé : elle s'efface en passant derrière lui (les deux noms ne se mélangent plus).
    fun fade(key: Any): Float = if (phase == 2 && dest.containsKey(key)) kotlin.math.abs(2f * left - 1f) else 1f
    fun flipStart() {
        val l = state.layoutInfo.visibleItemsInfo.map { it.key to it.offset + shift(it.key) }
        from.clear()
        from.putAll(l)
        phase = 1
    }
    // Touche maintenue : la place suivante seulement quand le mouvement en cours est presque fini.
    val settled get() = phase == 0 || (phase == 2 && left < 0.25f)
    fun flipEnd() { phase = 0 }
    // target = élément à mettre en haut de la liste. Faux : trop loin (To top / To bottom), au défilement habituel de le faire.
    suspend fun flipRun(target: Int): Boolean {
        var last = androidx.compose.runtime.withFrameNanos { it }      // le nouvel ordre est en place
        val li = state.layoutInfo
        val vis = li.visibleItemsInfo
        val first = vis.firstOrNull()
        if (first == null || kotlin.math.abs(target - first.index) > 3) { phase = 0; return false }
        var d = vis.firstOrNull { it.index == target }?.offset?.toFloat()
            ?: (first.offset - (first.index - target) * vis.last().size).toFloat()
        // Début ou fin de la liste : elle ne va pas plus loin.
        val end = vis.last()
        if (end.index == li.totalItemsCount - 1) d = minOf(d, (end.offset + end.size - (li.viewportEndOffset - li.afterContentPadding)).coerceAtLeast(0).toFloat())
        if (first.index == 0) d = maxOf(d, first.offset.toFloat())
        dest.clear()
        for (v in vis) { val f = from[v.key] ?: continue; if (kotlin.math.abs(f - v.offset) > 0.5f) dest[v.key] = v.offset - d }
        left = 1f
        phase = 2
        var t = 0f
        var done = 0f
        while (t < 130f) {
            val n = androidx.compose.runtime.withFrameNanos { it }
            t += ((n - last) / 1_000_000f).coerceIn(0f, 25f)
            last = n
            val k = (1f - t / 130f).coerceAtLeast(0f)
            val step = d * (1f - k * k) - done
            done += step
            state.dispatchRawDelta(step)
            left = k * k
        }
        phase = 0
        if (state.firstVisibleItemIndex != target || state.firstVisibleItemScrollOffset != 0) state.scrollToItem(target)
        return true
    }

    // Réglages en lignes (voir Lines.kt) : place -> réglage (vrai) ou titre (faux) ; lineFoc = place de la ligne choisie.
    val rows = androidx.compose.runtime.mutableStateMapOf<Int, Boolean>()
    var lineFoc by mutableStateOf(-1)
    private fun head(v: androidx.compose.foundation.lazy.LazyListItemInfo) = rows[v.index]?.not() ?: (rowH > 0f && v.size < rowH * 0.6f)

    // Écart (en px) entre la ligne actuelle et la suivante / précédente sélectionnable (titre de section sauté).
    fun stride(curTopInList: Float, dir: Int): Float {
        val vis = state.layoutInfo.visibleItemsInfo
        val cur = vis.minByOrNull { kotlin.math.abs(it.offset - curTopInList) } ?: return 0f
        var n = vis.firstOrNull { it.index == cur.index + dir } ?: return 0f
        if (head(n)) n = vis.firstOrNull { it.index == n.index + dir } ?: return 0f
        return (n.offset - cur.offset).toFloat()
    }

    // Bas : avant que la sélection ne descende, si la ligne suivante (et son titre de section) ne tient pas entière
    // au-dessus du fondu, la liste monte d'un nombre de lignes ENTIÈRES (la ligne du haut reste entière).
    fun edgeDown(curTopInList: Float) {
        val vis = state.layoutInfo.visibleItemsInfo
        val cur = vis.minByOrNull { kotlin.math.abs(it.offset - curTopInList) } ?: return
        var next = vis.firstOrNull { it.index == cur.index + 1 } ?: return
        // Titre de section (ligne basse, non sélectionnable) : on prend aussi la ligne qui suit.
        if (head(next)) next = vis.firstOrNull { it.index == next.index + 1 } ?: next
        val limit = (bottom - top) - fadePx
        val need = next.offset + next.size - limit
        if (need <= 1f || !state.canScrollForward) return
        val target = vis.firstOrNull { it.offset >= need - 1f } ?: return
        state.dispatchRawDelta(target.offset.toFloat())
    }
}
// Ligne d'une liste qu'on peut réordonner (voir PanelList.flipRun) ; moved = l'élément déplacé, dessiné au-dessus des autres.
fun Modifier.flip(pl: PanelList?, key: Any, moved: Boolean): Modifier =
    if (pl == null) this else this.zIndex(if (moved) 1f else 0f).graphicsLayer {
        translationY = pl.shift(key)
        alpha = if (moved) 1f else pl.fade(key)
    }
val LocalPanelList = androidx.compose.runtime.compositionLocalOf<PanelList?> { null }
// Champ de texte en train de prendre la sélection (ouverture d'une page « Rename », « EPG ID »…) : la colonne de gauche attend.
object PInputHold { @Volatile var on = false }
// Pages des réglages : défilement "au bord" par lignes entières (comme les Paramètres d'Android TV) au lieu de la règle
// de la 4e ligne (gardée pour les listes d'édition des chaînes et des catégories).
val LocalEdgeScroll = androidx.compose.runtime.compositionLocalOf { false }
// Pages de réglages aux lignes de hauteurs différentes (titres de section, lignes à 2 textes) : toute la liste glisse
// doucement sous la 4e ligne (comme Sparkle), au lieu de « saut d'une ligne + textes qui glissent ».
val LocalGlide = androidx.compose.runtime.compositionLocalOf { false }

@OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
@Composable
fun PanelShell(
    title: String,
    onBack: () -> Unit,
    backEnabled: Boolean = true,
    actions: (@Composable ColumnScope.() -> Unit)? = null,
    scrollTo: Int = 0,
    follow: Any? = null,          // change de valeur après un déplacement -> la liste suit l'élément
    followIndex: Int = -1,        // position (dans la liste) de l'élément à garder visible
    sideTools: Boolean = false,   // panneaux d'édition : les boutons vont dans la colonne de gauche (touche Gauche)
    top: (@Composable () -> Unit)? = null,  // bloc fixe au-dessus de la liste (ne défile pas, jamais coupé), ex. aperçu
    content: LazyListScope.() -> Unit
) {
    if (backEnabled) BackHandler { onBack() }
    val pmem = LocalPMem.current
    val pmKey = remember { pmem?.page?.invoke()?.let { "$it|$title" } }
    val savedPos = pmKey?.let { pmem?.pos?.get(it) }
    // À l'ouverture, la liste est placée directement avec l'élément choisi sur la 4e ligne (la règle du cadre fixe) :
    // plus de petite glissade d'une ligne juste après l'ouverture. Listes « au bord » : position d'origine (3e ligne).
    val openRow = if (LocalEdgeScroll.current) 2 else 3
    val lstate = androidx.compose.foundation.lazy.rememberLazyListState(
        initialFirstVisibleItemIndex = savedPos?.first ?: (scrollTo - openRow).coerceAtLeast(0),
        initialFirstVisibleItemScrollOffset = savedPos?.second ?: 0
    )
    if (pmem != null && pmKey != null) DisposableEffect(Unit) {
        onDispose { pmem.pos[pmKey] = lstate.firstVisibleItemIndex to lstate.firstVisibleItemScrollOffset }
    }
    val pl = remember { PanelList(lstate) }
    // L'ordre vient de changer : on note où sont les lignes avant qu'elles ne soient replacées.
    val order0 = remember { arrayOf(follow) }
    if (order0[0] != follow) {
        order0[0] = follow
        if (followIndex >= 0) androidx.compose.runtime.snapshots.Snapshot.withoutReadObservation { pl.flipStart() }
    }
    // Après "Move up / To top"... : la liste défile pour que l'élément déplacé reste à l'écran.
    var followFirst by remember { mutableStateOf(true) }
    LaunchedEffect(follow) {
        if (followFirst) { followFirst = false; return@LaunchedEffect }
        if (followIndex < 0) { pl.flipEnd(); return@LaunchedEffect }
        // Comme Google TV (réorganiser les applis) : l'élément déplacé reste sur la 4e ligne et c'est la liste
        // qui glisse d'une ligne à chaque appui (animation douce) ; près du début / de la fin, il va jusqu'au bord.
        try {
            val target = (followIndex - 3).coerceAtLeast(0)
            if (!pl.flipRun(target) && (lstate.firstVisibleItemIndex != target || lstate.firstVisibleItemScrollOffset != 0))
                lstate.animateScrollToItem(target)
        } catch (e: Exception) { if (e is kotlinx.coroutines.CancellationException) throw e }
    }
    pl.scope = rememberCoroutineScope()
    val edgeMode = LocalEdgeScroll.current
    // Toutes les listes sur la 4e ligne glissent entières, cadre et texte ensemble. (Avant, sur certaines pages, seuls les textes
    // glissaient dans des lignes fixes : partis d'une ligne plus bas, ils étaient coupés et toute la liste était vide un instant.)
    pl.glide = LocalGlide.current || !edgeMode
    val act = remember { ActScope(FocusRequester()) }
    CompositionLocalProvider(LocalPanelList provides pl, LocalActScope provides act) {
    val snav = LocalSNav.current
    val side = if (snav == null) LocalPSide.current else null
    val two = snav != null || side != null
    val toolsLeft = side != null && sideTools && actions != null
    // Menu de gauche dessiné une seule fois par SNavFrame (il ne clignote plus en changeant de section) : ici, seulement la liste.
    val hosted = LocalSNavHosted.current && snav != null
    val lines = !Th.atelier
    Row(Modifier.fillMaxSize()) {
        if (!two) {
            Box(Modifier.weight(0.48f).fillMaxHeight().background(Th.scrim))
            Box(Modifier.width(1.dp).fillMaxHeight().rule(Th.divider))
        } else if (!hosted) {
            // Deux colonnes : la vidéo reste visible à gauche et se fond dans le panneau.
            Box(Modifier.weight(1f).fillMaxHeight().background(sideVeil(setBg())))
            Column(Modifier.width(196.dp).fillMaxHeight().background(setBg()).padding(start = 14.dp, end = 10.dp, top = 28.dp)) {
                if (snav?.head != null) Box(Modifier.padding(start = 6.dp, bottom = 16.dp)) { snav.head?.invoke() }
                else Text(tr(if (snav != null) "Settings" else if (toolsLeft) "Tools" else side!!.label), color = Th.sel, fontSize = 22.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(start = 6.dp, bottom = 14.dp))
                if (snav != null) {
                    SNavItems(snav)
                } else {
                    // Ce qu'on modifie ; sur les pages à outils (plusieurs éléments cochés), seulement les outils.
                    if (!toolsLeft || side!!.keepCard) side!!.card(toolsLeft)
                    if (toolsLeft) {
                        if (side!!.keepCard) Box(Modifier.padding(start = 6.dp, top = 14.dp, bottom = 8.dp).fillMaxWidth().height(1.dp).rule(Th.divider))
                        // Outils : Haut / Bas restent dans la colonne, Droite revient à la liste.
                        Column(
                            Modifier.weight(1f).fillMaxWidth()
                                .onFocusChanged { pl.onTools = it.hasFocus }
                                .focusProperties { exit = { d -> if (d == androidx.compose.ui.focus.FocusDirection.Up || d == androidx.compose.ui.focus.FocusDirection.Down || d == androidx.compose.ui.focus.FocusDirection.Left) FocusRequester.Cancel else FocusRequester.Default } }
                                .focusGroup()
                                .verticalScroll(androidx.compose.foundation.rememberScrollState())
                                .padding(top = 2.dp)
                                .padding(bottom = 18.dp),
                        ) { CompositionLocalProvider(LocalSideTool provides true) { actions?.invoke(this) } }
                    }
                }
            }
            Box(Modifier.width(1.dp).fillMaxHeight().rule(Th.divider))
        }
        Row(
            (if (!two) Modifier.weight(0.52f) else if (hosted) Modifier.fillMaxWidth() else Modifier.width(400.dp)).fillMaxHeight().background(setBg())
        ) {
            Column(Modifier.weight(1f).fillMaxHeight().padding(start = 24.dp, end = 16.dp, top = 28.dp)) {
                if (title.isNotEmpty()) {
                    Text(
                        tr(title), color = Th.sel, fontSize = 22.sp, fontWeight = FontWeight.Bold,
                        maxLines = 2, overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(start = 4.dp, bottom = 12.dp)
                    )
                }
                if (top != null) top()
                LazyColumn(
                    Modifier.weight(1f).fillMaxWidth()
                        // Deux colonnes : Haut en haut de la liste ne saute plus dans les sections ; Bas en bas va aux boutons (Save…).
                        .then(
                            if (two) Modifier.focusProperties {
                                enter = { pl.entry() ?: FocusRequester.Default }
                                exit = { d ->
                                    when (d) {
                                        androidx.compose.ui.focus.FocusDirection.Up, androidx.compose.ui.focus.FocusDirection.Right -> FocusRequester.Cancel
                                        androidx.compose.ui.focus.FocusDirection.Down -> if (act.used && !toolsLeft) act.req else FocusRequester.Cancel
                                        // Panneaux d'édition : Gauche va aux outils (s'il y en a), sinon ne fait rien.
                                        androidx.compose.ui.focus.FocusDirection.Left -> if (side == null) FocusRequester.Default else if (toolsLeft && act.used) act.req else FocusRequester.Cancel
                                        else -> FocusRequester.Default
                                    }
                                }
                            } else Modifier
                        )
                        .onGloballyPositioned { val r = it.boundsInWindow(); pl.top = r.top; pl.bottom = r.bottom; pl.bar.co[0] = it }
                        .graphicsLayer { compositingStrategy = androidx.compose.ui.graphics.CompositingStrategy.Offscreen }
                        .drawWithContent {
                            drawContent()
                            // Fondu doux en haut / en bas quand la liste défile : plus d'éléments coupés net
                            val h = this.size.height
                            val f = (22.dp.toPx() / h).coerceIn(0.01f, 0.2f)
                            pl.fadePx = 22.dp.toPx()
                            // Fondu en haut partout (comme en bas) : il disparaît quand on revient tout en haut de la liste.
                            val li = lstate.layoutInfo
                            val vis = li.visibleItemsInfo
                            // Hauteur du fondu = partie encore visible de la ligne coupée (au plus 22 dp) : quand c'est un titre
                            // de section presque sorti (ex. « VIDEO » au-dessus de la 1re ligne), le fondu ne déborde plus sur la ligne entière.
                            val maxF = 22.dp.toPx()
                            val topPx = vis.firstOrNull()?.let { if (it.offset < li.viewportStartOffset - 1) (it.offset + it.size - li.viewportStartOffset).toFloat().coerceIn(0f, maxF) else 0f } ?: 0f
                            val botPx = vis.lastOrNull()?.let { if (it.offset + it.size > li.viewportEndOffset + 1) (li.viewportEndOffset - it.offset).toFloat().coerceIn(0f, maxF) else 0f } ?: 0f
                            val topCut = topPx > 0.5f
                            val botCut = botPx > 0.5f
                            // Toutes les listes : le fondu ne couvre qu'une ligne coupée au bord, jamais une ligne entière
                            // (celle qu'on sélectionne en haut ou en bas reste nette).
                            val topF = if (topCut) (topPx / h).coerceIn(0.001f, f) else 0f
                            val botF = if (botCut) (botPx / h).coerceIn(0.001f, f) else 0f
                            drawRect(
                                androidx.compose.ui.graphics.Brush.verticalGradient(
                                    0f to (if (topF > 0f) Color.Transparent else Color.Black),
                                    (if (topF > 0f) topF else 0.001f) to Color.Black,
                                    (1f - (if (botF > 0f) botF else 0.001f)) to Color.Black,
                                    1f to (if (botF > 0f) Color.Transparent else Color.Black)
                                ),
                                blendMode = androidx.compose.ui.graphics.BlendMode.DstIn
                            )
                        },
                    state = lstate,
                    // Réglages (lignes entières) : pas de marge en haut (aucun bout de ligne au-dessus de la première),
                    // petite marge en bas (une page qui tient à l'écran ne défile pas du tout).
                    // Réglages : une marge en haut et en bas, pour que le cadre (et le reflet) de la ligne choisie ne soit jamais
                    // rogné par le bord de la liste quand elle est tout en haut ou tout en bas.
                    contentPadding = if (edgeMode) PaddingValues(top = 10.dp, bottom = 12.dp) else PaddingValues(top = 6.dp, bottom = 40.dp)
                ) { if (lines) LineScope(this).content() else content() }
                // Deux colonnes : pas de colonne de boutons à droite. Seuls les vrais boutons (Save, Delete…) restent,
                // sous la liste ; Done / Back / Close / Cancel disparaissent (la touche Retour fait la même chose).
                if (two && actions != null && !toolsLeft) {
                    Column(
                        Modifier.fillMaxWidth().focusGroup().padding(top = 6.dp, bottom = 18.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) { actions() }
                }
            }
            if (!two && actions != null) {
                Column(
                    Modifier.width(130.dp).fillMaxHeight().background(if (Th.light) Color(0x1A000000) else Color(0xB3000000))
                        .focusProperties { enter = { act.req } }
                        .focusGroup()
                        .padding(start = 8.dp, end = 8.dp, top = 70.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) { actions() }
            }
        }
    }
    }
}

// Fenêtre modale (garde le focus de la télécommande dans le panneau).
// Les sections de la colonne de gauche. La sélection reste sur la 4e ligne et c'est la colonne qui glisse dessous
// (comme les catégories de la liste des chaînes) ; près de la fin, elle descend jusqu'au bas.
@Composable
fun ColumnScope.SNavItems(snav: SNav) {
    val fid = snav.focusId ?: snav.active
    // Gauche depuis la liste : retour sur la section ouverte (pas celle qui se trouve à la même hauteur).
    val navReqs = remember(snav.items) { snav.items.associate { it.first to FocusRequester() } }
    val sc = androidx.compose.foundation.rememberScrollState()
    val scope = rememberCoroutineScope()
    val rowPx = with(androidx.compose.ui.platform.LocalDensity.current) { 48.dp.toPx() }   // 44 dp + 2 × 2 dp de marge
    // La colonne a-t-elle déjà la sélection ? Alors on ne « rappelle » plus la section ouverte
    // (en parcourant vite, elle reprenait la sélection : ça descendait, remontait puis redescendait).
    val inCol = remember { booleanArrayOf(false) }
    // La section ouverte ne reprend la sélection qu'à l'ouverture du panneau (sinon, Droite juste au moment
    // où la page changeait : la sélection revenait sur la catégorie).
    val opening = remember { booleanArrayOf(true) }
    LaunchedEffect(Unit) { delay(700); opening[0] = false }
    val foc = snav.foc
    if (foc != null) {
        SideEffect { foc.take = { navReqs[fid]?.let { it.requestFocus(); true } ?: false } }
        DisposableEffect(foc) { onDispose { foc.take = null; foc.inCol = false } }
    }
    // Petite barre dorée : dans la colonne, elle suit la sélection tout de suite (la page suit 0,3 s après) ;
    // hors de la colonne, elle reste sur la section ouverte.
    var colFoc by remember { mutableStateOf(false) }
    var focId by remember { mutableStateOf<String?>(null) }
    val scrollJob = remember { arrayOfNulls<kotlinx.coroutines.Job>(1) }
    Column(
        Modifier.weight(1f, fill = false)
            .onFocusChanged { inCol[0] = it.hasFocus; colFoc = it.hasFocus; snav.foc?.inCol = it.hasFocus }
            .focusProperties {
                // Juste après un appui long sur OK dans un panneau déjà ouvert (la page change pendant que la touche est encore
                // enfoncée) : la colonne ne prend pas la sélection au passage — elle va sur le premier élément de la nouvelle page.
                // Jamais à l'ouverture du panneau (ex. « Edit channel » ouvert par appui long : la colonne doit prendre la sélection).
                enter = { if (PInputHold.on || (!opening[0] && HoldGuard.block && System.currentTimeMillis() - HoldGuard.since < 500)) FocusRequester.Cancel else navReqs[fid] ?: FocusRequester.Default }
                // Haut / Bas restent dans la colonne des sections.
                exit = { d -> if (d == androidx.compose.ui.focus.FocusDirection.Up || d == androidx.compose.ui.focus.FocusDirection.Down) FocusRequester.Cancel else FocusRequester.Default }
            }
            .focusGroup()
            // Même principe : la colonne avance d'une ligne avant que la sélection ne bouge (cadre fixe sur la 4e ligne).
            .onPreviewKeyEvent { e ->
                if (e.type == KeyEventType.KeyDown && (e.key == Key.DirectionDown || e.key == Key.DirectionUp)) {
                    val i = snav.items.indexOfFirst { it.first == focId }
                    val to = i + if (e.key == Key.DirectionDown) 1 else -1
                    if (i >= 0 && to in snav.items.indices) {
                        val t = ((to - 3) * rowPx).toInt().coerceIn(0, sc.maxValue)
                        if (t != sc.value) { scrollJob[0]?.cancel(); sc.dispatchRawDelta((t - sc.value).toFloat()) }
                    }
                }
                false
            }
            .verticalScroll(sc)
            .padding(bottom = 18.dp)
    ) {
        snav.items.forEachIndexed { i, (id, lab) ->
            SNavItem(id, lab, snav.active == id, if (id == fid && !inCol[0] && opening[0]) snav.focusNav else null, snav.icons,
                // La sélection reste dans la colonne : la liste de droite ne prend pas le focus (focusNav), puis on relâche.
                onFocusGo = if (snav.focusGo && id !in snav.noGo) ({
                    snav.focusNav[0] = true; snav.go(id)
                    scope.launch { delay(250); snav.focusNav[0] = false }
                }) else null,
                ext = navReqs[id],
                mark = if (colFoc && snav.focusGo) focId == id else snav.active == id,
                onFocused = {
                    focId = id
                    val t = ((i - 3) * rowPx).toInt().coerceIn(0, sc.maxValue)
                    if (t != sc.value) { scrollJob[0]?.cancel(); scrollJob[0] = scope.launch { try { sc.animateScrollTo(t) } catch (e: Exception) { if (e is kotlinx.coroutines.CancellationException) throw e } } }
                }
            ) { snav.go(id) }
        }
    }
}

// Cadre à deux colonnes dont la colonne de gauche (les sections) est construite une seule fois :
// en changeant de section, seul le côté droit change (comme les réglages d'Android TV / Apple TV) — plus de clignotement.
val LocalSNavHosted = androidx.compose.runtime.compositionLocalOf { false }
@Composable
fun SNavFrame(snav: SNav?, content: @Composable () -> Unit) {
    if (snav == null) {
        CompositionLocalProvider(LocalSNav provides null) { content() }
        return
    }
    CompositionLocalProvider(LocalSNav provides snav) {
        Row(Modifier.fillMaxSize()) {
            // La vidéo reste visible à gauche et se fond dans le panneau.
            val bg = setBg()
            Box(Modifier.weight(1f).fillMaxHeight().background(sideVeil(bg)))
            Column(Modifier.width(196.dp).fillMaxHeight().background(bg).padding(start = 14.dp, end = 10.dp, top = 28.dp)) {
                val h = snav.head
                if (h != null) Box(Modifier.padding(start = 6.dp, bottom = 16.dp)) { h() }
                else Text(tr("Settings"), color = Th.sel, fontSize = 22.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(start = 6.dp, bottom = 14.dp))
                SNavItems(snav)
            }
            Box(Modifier.width(1.dp).fillMaxHeight().rule(Th.divider))
            Box(Modifier.width(400.dp).fillMaxHeight()) {
                CompositionLocalProvider(LocalSNavHosted provides true) { content() }
            }
        }
    }
}

@Composable
fun PanelDialogHost(onBack: () -> Unit, content: @Composable () -> Unit) {
    Dialog(onDismissRequest = onBack, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        // Une fenêtre ouverte depuis un panneau à sections (ex. éditeur de chaîne depuis les réglages) dessine ses propres colonnes.
        CompositionLocalProvider(LocalSNavHosted provides false) { content() }
    }
}

@Composable
fun PanelDialog(
    title: String,
    onBack: () -> Unit,
    actions: (@Composable ColumnScope.() -> Unit)? = null,
    side: PSide? = null,
    sideTools: Boolean = false,
    content: LazyListScope.() -> Unit
) {
    DarkZone()
    PanelDialogHost(onBack) {
        CompositionLocalProvider(LocalPSide provides side) { PanelShell(title, onBack, false, actions, 0, sideTools = sideTools, content = content) }
    }
}

// Mémoire du dernier choix par page des réglages : au retour, le focus revient sur l'entrée choisie.
class PMem(val page: () -> String) {
    val last = HashMap<String, String>()
    // Position de la liste de chaque page (retour d'une liste de choix : la ligne quittée est de nouveau à l'écran).
    val pos = HashMap<String, Pair<Int, Int>>()
}
val LocalPMem = androidx.compose.runtime.compositionLocalOf<PMem?> { null }

@Composable
fun PItem(
    title: String,
    sub: String,
    onClick: () -> Unit,
    autoFocus: Boolean = false,
    icon: String = "",
    onLong: (() -> Unit)? = null,
    leading: (@Composable (Boolean) -> Unit)? = null,
    trailing: (@Composable (Boolean) -> Unit)? = null,
    onFocus: () -> Unit = {},
    titleSize: Int = 16,
    subView: (@Composable (Boolean) -> Unit)? = null   // à la place du sous-titre (ex. « NOW · 38 min left » et sa barre)
) {
    var f by remember { mutableStateOf(false) }
    val fired = remember { booleanArrayOf(true) }
    val fr = remember { FocusRequester() }
    val pl = LocalPanelList.current
    val scope = rememberCoroutineScope()
    val dens = androidx.compose.ui.platform.LocalDensity.current
    val focusMgr = androidx.compose.ui.platform.LocalFocusManager.current
    val co = remember { arrayOfNulls<androidx.compose.ui.layout.LayoutCoordinates>(1) }
    val mem = LocalPMem.current
    val edge = LocalEdgeScroll.current
    // Dans un panneau : ligne simple, sans case (Lines.kt).
    val line = pl != null && !Th.atelier
    val lineIx = LocalLineIx.current
    val gapV = if (line) 1.dp else 3.dp
    if (line && pl != null && lineIx >= 0) androidx.compose.runtime.SideEffect { if (pl.rows[lineIx] != true) pl.rows[lineIx] = true }
    val saved = mem?.last?.get(mem.page())
    // Lu une seule fois : sinon, après une mise à jour de la liste, l'élément prenait le focus et le sortait de la colonne de gauche.
    val navFirst0 = LocalSNav.current?.focusNav?.get(0) == true
    val navFirst = remember { navFirst0 }
    val isEntry = if (mem != null && saved != null) saved == title else autoFocus
    val autoFocus = if (navFirst) false else isEntry
    val onClick = if (mem != null) ({ mem.last[mem.page()] = title; onClick() }) else onClick
    if (pl != null) {
        DisposableEffect(isEntry) {
            if (isEntry) pl.auto = fr
            // L'élément sélectionné disparaît (ex. chaîne supprimée rétablie) : le focus automatique est de nouveau permis.
            onDispose { if (pl.auto === fr) pl.auto = null; if (pl.last === fr) { pl.last = null; pl.autoDone = false }; pl.tops.remove(fr) }
        }
    }
    if (autoFocus) {
        LaunchedEffect(Unit) {
            delay(120)
            if (pl != null && (pl.autoDone || pl.last != null || (pl.opened && pl.onTools))) return@LaunchedEffect
            try { fr.requestFocus(); if (pl != null) pl.autoDone = true } catch (ex: Exception) { }
        }
    }
    Row(
        // Pages qui glissent : c'est la liste qui se place (PanelList.aim), jamais le système.
        (if (pl != null && pl.glide && !edge) ownBarScroll(pl.bar) else Modifier).fillMaxWidth()
            .then(if (line && pl != null) Modifier.drawBehind {
                if (lineAbove(lineIx, pl.rows, pl.lineFoc)) drawRect(Th.w(0x52), androidx.compose.ui.geometry.Offset(12.dp.toPx(), 0f), androidx.compose.ui.geometry.Size(size.width - 24.dp.toPx(), 1.dp.toPx()))
            } else Modifier)
            .padding(vertical = gapV).clip(RoundedCornerShape(9.dp))
            .focusRequester(fr)
            // Fond uni du thème + fin liseré clair (sans dégradé)
            .then(if (line) Modifier else Modifier.background(Th.cell).glassEdge(RoundedCornerShape(9.dp), if (f) 1f else 0f))
            .then(if (f) Modifier.background(if (Th.solidFocus) Th.focusBg else if (Th.light) Color(0x14000000) else Th.lift(0x22)) else Modifier)
            // Sélection : même cadre verre que les listes et les cartes, en plus fin.
            .then(if (f) Modifier.glassFrame(RoundedCornerShape(9.dp), width = 2.dp) else Modifier)
            .onGloballyPositioned {
                co[0] = it
                if (pl != null) {
                    pl.tops[fr] = it.boundsInWindow().top
                    val h = it.size.height + with(dens) { (gapV * 2).toPx() }
                    if (h > 0f && (pl.rowH <= 0f || h < pl.rowH)) pl.rowH = h
                }
            }
            .onFocusChanged {
                f = it.isFocused
                if (it.isFocused) onFocus()
                if (line && pl != null) { if (it.isFocused) pl.lineFoc = lineIx else if (pl.lineFoc == lineIx) pl.lineFoc = -1 }
                // Dès qu'on est dans la liste, la sélection automatique d'ouverture est terminée : un premier élément
                // qui revient à l'écran (après être sorti en défilant) ne reprend plus la sélection (saut tout en haut).
                if (it.isFocused && pl != null) { pl.last = fr; pl.autoDone = true; pl.opened = true }
                if (it.isFocused && pl != null && pl.glide && !edge) {
                    val c = co[0]
                    if (c != null && c.isAttached) pl.aim(c.localToWindow(androidx.compose.ui.geometry.Offset.Zero).y - pl.top)
                } else if (it.isFocused && pl != null) scope.launch {
                    // Garde l'élément sélectionné entièrement visible, loin du bord et du fondu.
                    delay(90)
                    val c = co[0]
                    if (c != null && c.isAttached) {
                        val r = c.boundsInWindow()
                        // Comme les catégories de la liste des chaînes : la sélection reste sur la 4e ligne et la liste glisse dessous ;
                        // au début et à la fin de la liste, elle va jusqu'au bord.
                        val rowH = if (pl.rowH > 0f) pl.rowH else r.height + with(dens) { (gapV * 2).toPx() }
                        // Premier élément à moitié caché en haut (sous le fondu) : la liste revient tout en haut, sans coupure.
                        if (pl.state.firstVisibleItemIndex == 0 && pl.state.firstVisibleItemScrollOffset > 0 && r.top < pl.top + rowH) {
                            try { pl.state.animateScrollToItem(0) } catch (e: Exception) { if (e is kotlinx.coroutines.CancellationException) throw e }
                            return@launch
                        }
                        // Réglages : défilement au bord (géré à l'appui), pas de règle de la 4e ligne ; la ligne choisie
                        // garde toujours une petite marge avec le bord (avant, en montant, elle se collait au bord et son cadre était rogné).
                        if (edge) {
                            val pad = with(dens) { 10.dp.toPx() }
                            try {
                                if (r.top < pl.top + pad && pl.state.canScrollBackward) pl.state.animateScrollBy(r.top - (pl.top + pad))
                                else if (r.bottom > pl.bottom - pad && pl.state.canScrollForward) pl.state.animateScrollBy(r.bottom - (pl.bottom - pad))
                            } catch (e: Exception) { if (e is kotlinx.coroutines.CancellationException) throw e }
                            return@launch
                        }
                        val d = r.top - (pl.top + 3f * rowH)
                        try {
                            if (d > 1f && pl.state.canScrollForward) pl.state.animateScrollBy(d)
                            else if (d < -1f && pl.state.canScrollBackward) pl.state.animateScrollBy(d)
                        } catch (e: Exception) { if (e is kotlinx.coroutines.CancellationException) throw e }
                    }
                }
            }
            .onPreviewKeyEvent {
                // Sur la 4e ligne : la liste avance d'une ligne avant que la sélection ne bouge (même image) ;
                // le cadre reste en place, plus de saut en deux temps.
                // Réglages : défilement au bord, par lignes entières.
                if (pl != null && edge && it.type == KeyEventType.KeyDown && it.key == Key.DirectionDown) {
                    val c = co[0]
                    if (c != null && c.isAttached) pl.edgeDown(c.boundsInWindow().top - pl.top)
                }
                if (pl != null && !edge && it.type == KeyEventType.KeyDown && (it.key == Key.DirectionDown || it.key == Key.DirectionUp)) {
                    if (pl.glide && pl.wait(it.nativeKeyEvent.eventTime, it.nativeKeyEvent.repeatCount > 0)) return@onPreviewKeyEvent true
                    val c = co[0]
                    if (!pl.glide && c != null && c.isAttached) {
                        val r = c.boundsInWindow()
                        val rowH = if (pl.rowH > 0f) pl.rowH else r.height + with(dens) { (gapV * 2).toPx() }
                        val line4 = pl.top + 3f * rowH
                        val down = it.key == Key.DirectionDown
                        val atLine = if (down) r.top >= line4 - 2f && pl.state.canScrollForward
                                     else r.top <= line4 + 2f && pl.state.canScrollBackward
                        if (atLine) {
                            val st = pl.stride(r.top - pl.top, if (down) 1 else -1)
                            if (st != 0f) {
                                // Même image : la liste avance d'une ligne et la sélection passe à la suivante -> le cadre reste sur la 4e ligne.
                                val used = pl.state.dispatchRawDelta(st)
                                if (kotlin.math.abs(used) > 0.5f) {
                                    focusMgr.moveFocus(if (down) androidx.compose.ui.focus.FocusDirection.Down else androidx.compose.ui.focus.FocusDirection.Up)
                                    // Les textes partent de leur ancienne place et glissent jusqu'à la nouvelle.
                                    pl.startSlide(used, it.nativeKeyEvent.repeatCount > 0)
                                    return@onPreviewKeyEvent true
                                }
                            }
                        }
                    }
                }
                if (holdGuard(it)) true else if (onLong != null) okLong(it, fired, onClick, onLong) else false
            }
            .clickable { onClick() }
            // Cadre fixe : seul le contenu (textes, icônes) glisse ; le fond et le cadre de la ligne ne bougent pas.
            .then(if (pl != null && !edge && !pl.glide) Modifier.graphicsLayer { translationY = pl.slide.value } else Modifier)
            .padding(horizontal = 12.dp, vertical = if (line) 7.dp else 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (leading != null) {
            leading(f)
            Spacer(Modifier.width(14.dp))
        }
        if (icon.isNotBlank()) {
            // High Contrast : ligne choisie blanche -> fin contour d'ombre autour du logo (sinon un logo blanc disparaît).
            ShadowLogo(icon, false, Modifier.size(44.dp, 28.dp), halo = f && Th.paleFocus, w = 44.dp, h = 28.dp)
            Spacer(Modifier.width(14.dp))
        }
        Column(Modifier.weight(1f)) {
            Text(
                tr(title), color = if (f) (if (Th.solidFocus) Th.focusText else P_DARK) else Th.text, fontSize = titleSize.sp, fontWeight = FontWeight.Medium,
                maxLines = 1, softWrap = false, overflow = if (f) TextOverflow.Clip else TextOverflow.Ellipsis,
                modifier = if (f) Modifier.basicMarquee() else Modifier
            )
            if (subView != null) subView(f)
            else if (sub.isNotBlank()) {
                Text(
                    tr(sub), color = if (f) (if (Th.solidFocus) Th.focusSub else P_SUB_DARK) else P_SUB, fontSize = 12.sp,
                    maxLines = 1, softWrap = false, overflow = if (f) TextOverflow.Clip else TextOverflow.Ellipsis,
                    modifier = if (f) Modifier.basicMarquee() else Modifier
                )
            }
        }
        if (trailing != null) {
            Spacer(Modifier.width(12.dp))
            trailing(f)
        }
    }
}

@Composable
fun PSwitch(title: String, sub: String, on: Boolean, onToggle: () -> Unit, autoFocus: Boolean = false, onLong: (() -> Unit)? = null) {
    PItem(
        title, sub, onToggle, autoFocus = autoFocus, onLong = onLong,
        trailing = { f ->
            // Sur la sélection blanche (High Contrast) : piste sombre pour rester visible.
            val dark = f && Th.solidFocus
            val track = if (dark) (if (on) (if (Th.white) Color.White else Color(0xFF111111)) else (if (Th.white) Color(0xFF6B7480) else Color(0xFF9E9E9E))) else (if (on) Th.sel else Color(0xFF8A94A8))
            Box(
                Modifier.size(38.dp, 20.dp).clip(RoundedCornerShape(10.dp))
                    .background(track)
                    .then(if (dark) Modifier.softEdge(RoundedCornerShape(10.dp), if (Th.white) Color.White else Color(0xFF111111)) else Modifier)
            ) {
                Box(
                    Modifier.align(if (on) Alignment.CenterEnd else Alignment.CenterStart)
                        .padding(2.dp).size(16.dp).clip(CircleShape)
                        // Bouton sombre si la piste est claire (sinon le tout devient un bloc blanc).
                        .background(if (track.luminance() > 0.5f) Color(0xFF111111) else Color.White)
                )
            }
        }
    )
}

// Dossier des enregistrements, lisible : nom du disque et dossier (au lieu de « 1A2B-3C4D:Films »).
fun folderName(c: android.content.Context, uri: String): String {
    if (uri.isBlank()) return "On this device"
    return try {
        val id = android.provider.DocumentsContract.getTreeDocumentId(Uri.parse(uri))
        val vol = id.substringBefore(':'); val dir = id.substringAfter(':', "").replace("/", " › ")
        val disk = if (vol == "primary") "On this device" else if (android.os.Build.VERSION.SDK_INT < 24) "Drive" else
            (c.getSystemService(android.content.Context.STORAGE_SERVICE) as android.os.storage.StorageManager).storageVolumes
                .firstOrNull { it.uuid == vol }?.getDescription(c)?.ifBlank { null } ?: "Drive not connected"
        if (dir.isBlank()) disk else "$disk · $dir"
    } catch (e: Exception) { "Drive" }
}

// Ligne à deux textes qui ouvre une page (« › » à droite).
@Composable
fun PValue2(title: String, sub: String, onClick: () -> Unit) {
    PItem(title, sub, onClick, trailing = { f -> Text("›", color = if (f) (if (Th.solidFocus) Th.focusSub else P_SUB_DARK) else P_SUB, fontSize = 18.sp) })
}

// Réglage sur une ligne (comme Apple TV) : le nom à gauche, la valeur actuelle à droite en plus pâle, puis "›" (OK ouvre la liste).
@Composable
fun PValue(title: String, value: String, onClick: () -> Unit, autoFocus: Boolean = false) {
    PItem(
        title, "", onClick, autoFocus = autoFocus,
        trailing = { f ->
            Text(
                "${tr(value)}  ›", color = if (f) (if (Th.solidFocus) Th.focusSub else P_SUB_DARK) else P_SUB,
                fontSize = 14.sp, maxLines = 1, softWrap = false
            )
        }
    )
}

@Composable
fun PRadio(title: String, sub: String, selected: Boolean, onClick: () -> Unit, autoFocus: Boolean = false, onFocus: () -> Unit = {}, titleSize: Int = 16) {
    PItem(
        title, sub, onClick, autoFocus = autoFocus, onFocus = onFocus, titleSize = titleSize,
        leading = { f ->
            val c = if (f && Th.solidFocus) Th.focusText else if (selected) Th.sel else Th.text
            Box(Modifier.size(18.dp).softEdge(CircleShape, c, 2.dp).padding(4.dp)) {
                if (selected) Box(Modifier.fillMaxSize().clip(CircleShape).background(c))
            }
        }
    )
}

@Composable
fun PButton(label: String, onClick: () -> Unit, autoFocus: Boolean = false) {
    // Deux colonnes (réglages, panneaux d'édition) : la touche Retour remplace ces boutons.
    val two = LocalSNav.current != null || LocalPSide.current != null
    if (two && label in setOf("Done", "Back", "Close", "Cancel")) return
    var f by remember { mutableStateOf(false) }
    val fr = remember { FocusRequester() }
    // Le premier bouton du panneau (ex. Save) reçoit le focus quand on appuie sur Droite depuis la liste.
    val actSc = LocalActScope.current
    val first = remember { if (actSc != null && !actSc.used) { actSc.used = true; true } else false }
    if (autoFocus) {
        LaunchedEffect(Unit) {
            delay(120)
            try { fr.requestFocus() } catch (ex: Exception) { }
        }
    }
    // Outils de la colonne de gauche : même style que les sections des réglages (icône + texte, sans tuile).
    if (LocalSideTool.current) {
        val sh9 = RoundedCornerShape(9.dp)
        Row(
            Modifier.fillMaxWidth().padding(vertical = 2.dp).height(42.dp).clip(sh9)
                .then(if (autoFocus) Modifier.focusRequester(fr) else Modifier)
                .then(if (first && actSc != null) Modifier.focusRequester(actSc.req) else Modifier)
                .background(if (f) (if (Th.solidFocus) Th.focusBg else if (Th.light) Color(0x14000000) else Th.lift(0x22)) else Color.Transparent)
                .then(if (f) Modifier.glassFrame(sh9, width = 2.dp) else Modifier)
                .onFocusChanged { f = it.isFocused }
                .onPreviewKeyEvent { holdGuard(it) }
                .clickable { onClick() }
                .padding(horizontal = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            val ink = if (f) (if (Th.solidFocus) Th.focusText else Th.text) else Th.sub
            ToolIcon(label, ink)
            Spacer(Modifier.width(12.dp))
            Text(tr(label), color = ink, fontSize = 15.sp, fontWeight = if (f) FontWeight.Bold else FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        return
    }
    // Deux colonnes : même sélection que les listes (cadre verre fin, blanc plein en Contraste élevé).
    val sh = RoundedCornerShape(if (two) 9.dp else 6.dp)
    Box(
        Modifier.fillMaxWidth().clip(sh)
            .then(if (autoFocus) Modifier.focusRequester(fr) else Modifier)
            .then(if (first && actSc != null) Modifier.focusRequester(actSc.req) else Modifier)
            .background(
                if (f) (if (two && Th.solidFocus) Th.focusBg else if (Th.light) Color(0x14000000) else Th.lift(0x22))
                else if (two) Th.cell else Color.Transparent
            ).cloth(f && two, two)
            .then(if (f) (if (two) Modifier.glassFrame(sh, width = 2.dp) else Modifier.softEdge(sh, Th.sel, 2.dp)) else Modifier)
            .onFocusChanged { f = it.isFocused }
            .onPreviewKeyEvent { holdGuard(it) }
            .clickable { onClick() }
            .padding(horizontal = 12.dp, vertical = if (two) 7.dp else 8.dp)
    ) {
        Text(
            tr(label), color = if (f) (if (two && Th.solidFocus) Th.focusText else P_DARK) else Th.text,
            fontSize = if (two) 15.sp else 16.sp, fontWeight = if (f && two) FontWeight.SemiBold else FontWeight.Medium, maxLines = 1
        )
    }
}

// Titre de groupe, texte ou champ : pas de trait juste dessous.
@Composable
private fun NotALine() {
    val pl = LocalPanelList.current
    val ix = LocalLineIx.current
    if (pl != null && ix >= 0) androidx.compose.runtime.SideEffect { if (pl.rows[ix] != false) pl.rows[ix] = false }
}

@Composable
fun PHeader(t: String) {
    NotALine()
    Text(
        tr(t).uppercase(), color = Th.sel, fontSize = 12.sp, fontWeight = FontWeight.Bold,
        modifier = Modifier.padding(start = 12.dp, top = 12.dp, bottom = 4.dp)
    )
}

@Composable
fun PInfo(text: String, error: Boolean = false) {
    NotALine()
    Text(
        tr(text), color = if (error) Th.err else Th.text, fontSize = 13.sp,
        modifier = Modifier.padding(horizontal = 12.dp, vertical = 5.dp)
    )
}

@Composable
fun PInput(label: String, value: String, onChange: (String) -> Unit, autoFocus: Boolean = false, password: Boolean = false) {
    NotALine()
    val fr = remember { FocusRequester() }
    val kb = androidx.compose.ui.platform.LocalSoftwareKeyboardController.current
    val fm = androidx.compose.ui.platform.LocalFocusManager.current
    val pl = LocalPanelList.current
    // Le champ est l'entrée de la liste : le focus y va directement, sans passer d'abord par la colonne de gauche
    // (avant : la sélection sautait un instant sur la section à gauche, puis revenait à droite sur le champ).
    if (autoFocus && pl != null) DisposableEffect(Unit) { pl.auto = fr; onDispose { if (pl.auto === fr) pl.auto = null } }
    var foc by remember { mutableStateOf(false) }
    if (autoFocus) {
        // Pendant l'ouverture de la page, la colonne de gauche ne peut pas prendre la sélection (elle la reprenait
        // juste après l'arrivée sur le champ : sélection bloquée à gauche, lettres tapées perdues).
        DisposableEffect(Unit) { PInputHold.on = true; onDispose { PInputHold.on = false } }
        LaunchedEffect(Unit) {
            // Tout de suite, puis toutes les 40 ms pendant 0,6 s : si quelque chose l'a reprise, le champ la récupère.
            for (k in 0 until 15) {
                if (!foc) try { fr.requestFocus() } catch (ex: Exception) { }
                delay(40)
            }
            PInputHold.on = false
        }
    }
    val scope = rememberCoroutineScope()
    val dens = androidx.compose.ui.platform.LocalDensity.current
    val co = remember { arrayOfNulls<androidx.compose.ui.layout.LayoutCoordinates>(1) }
    Column(Modifier.fillMaxWidth().padding(vertical = 3.dp).onGloballyPositioned { co[0] = it }) {
        Text(tr(label), color = if (foc) Th.text else P_SUB, fontSize = 11.sp, modifier = Modifier.padding(start = 4.dp, bottom = 2.dp))
        androidx.compose.foundation.text.BasicTextField(
            value = value, onValueChange = onChange, singleLine = true,
            // Mot de passe : points à l'écran.
            visualTransformation = if (password) androidx.compose.ui.text.input.PasswordVisualTransformation() else androidx.compose.ui.text.input.VisualTransformation.None,
            textStyle = androidx.compose.ui.text.TextStyle(color = Th.text, fontSize = 15.sp),
            cursorBrush = androidx.compose.ui.graphics.SolidColor(Th.text),
            modifier = Modifier.fillMaxWidth()
                .then(if (autoFocus) Modifier.focusRequester(fr) else Modifier)
                .onFocusChanged {
                    foc = it.isFocused
                    if (!it.isFocused) kb?.hide()
                    else if (pl != null) scope.launch {
                        // Garde le champ entièrement visible (haut et bas du panneau)
                        delay(90)
                        val c = co[0]
                        if (c != null && c.isAttached) {
                            val r = c.boundsInWindow()
                            val m = with(dens) { 30.dp.toPx() }
                            val over = r.bottom - (pl.bottom - m)
                            val under = (pl.top + m) - r.top
                            try {
                                if (over > 1f) pl.state.animateScrollBy(over)
                                else if (under > 1f && pl.state.canScrollBackward) pl.state.animateScrollBy(-under)
                            } catch (e: Exception) { if (e is kotlinx.coroutines.CancellationException) throw e }
                        }
                    }
                }
                .onPreviewKeyEvent { ev ->
                    // OK dans le champ : ouvre le clavier, et la touche s'arrête là (elle ne remonte plus à la colonne de gauche).
                    if (ev.key == Key.DirectionCenter || ev.key == Key.Enter || ev.key == Key.NumPadEnter) {
                        if (ev.type == KeyEventType.KeyUp) kb?.show()
                        true
                    } else
                    if (ev.type == KeyEventType.KeyDown && (ev.key == Key.DirectionDown || ev.key == Key.DirectionUp)) {
                        kb?.hide()
                        fm.moveFocus(if (ev.key == Key.DirectionDown) androidx.compose.ui.focus.FocusDirection.Down else androidx.compose.ui.focus.FocusDirection.Up)
                        true
                    } else false
                },
            decorationBox = { inner ->
                Box(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(9.dp)).background(Th.cell)
                        .border(if (foc) 2.dp else 1.dp, if (foc) Th.sel else Th.divider, RoundedCornerShape(9.dp))
                        .padding(horizontal = 10.dp, vertical = 6.dp)
                ) { inner() }
            }
        )
    }
}

// ---------------------------------------------------------------------------
// Pistes audio et sous-titres (lecteur)
// ---------------------------------------------------------------------------
// Format de l'image : 0 Fit (tout l'image), 1 Zoom (agrandie sans déformer, bords coupés), 2 Fill (étirée).
// Direct : retenu par chaîne ; enregistrements / replay : pour la lecture en cours.
@OptIn(UnstableApi::class)
object PicMode {
    var main by mutableStateOf(0)
    var rec by mutableStateOf(0)
    fun load(ctx: android.content.Context, chId: Int) { main = ctx.getSharedPreferences("aspect", 0).getInt("ch_$chId", 0) }
    fun setMain(ctx: android.content.Context, chId: Int, m: Int) {
        main = m
        ctx.getSharedPreferences("aspect", 0).edit().apply { if (m == 0) remove("ch_$chId") else putInt("ch_$chId", m) }.apply()
    }
    // Les bandes noires des films sont souvent DANS l'image 16:9 : le simple mode "zoom" du lecteur ne change rien.
    // On agrandit donc la zone vidéo elle-même (le surplus sort de l'écran) :
    // Zoom = ×1.33 dans les deux sens (bandes d'un film 2.35/2.39:1 supprimées, côtés coupés, sans déformation) ;
    // Fill = ×1.33 en hauteur seulement (bandes supprimées, image étirée).
    fun resize(m: Int): Int =
        if (m == 2) androidx.media3.ui.AspectRatioFrameLayout.RESIZE_MODE_FILL
        else androidx.media3.ui.AspectRatioFrameLayout.RESIZE_MODE_FIT
    fun scaleX(m: Int): Float = if (m == 1) 1.33f else 1f
    fun scaleY(m: Int): Float = if (m == 1 || m == 2) 1.33f else 1f
}

@OptIn(UnstableApi::class)
@Composable
fun TracksDialog(tracks: Tracks, exo: ExoPlayer, pic: Int = -1, onPic: (Int) -> Unit = {}, onPicked: (Int, Tracks.Group?) -> Unit = { _, _ -> }, online: OnlineSubs? = null, shift: Int = -1, onShift: () -> Unit = {}, startSec: String = "", live: Boolean = false, progEnd: Long = 0L, onClose: () -> Unit) {
    val ctx = LocalContext.current
    val osScope = rememberCoroutineScope()
    LaunchedEffect(Unit) { SubStyle.load(ctx) }
    val audio = tracks.groups.filter { it.type == C.TRACK_TYPE_AUDIO }
    val text = tracks.groups.filter { it.type == C.TRACK_TYPE_TEXT }
    // Sous-titre OpenSubtitles en cours : les pistes du fichier sont coupées pendant ce temps.
    val extOn = online != null && online.active.value.isNotEmpty()
    val textOn = text.any { it.isSelected } || extOn
    // Le choix s'applique tout de suite et le panneau reste ouvert ; Retour ferme.
    fun pick(g: Tracks.Group) {
        if (g.type == C.TRACK_TYPE_TEXT) online?.off?.invoke()
        exo.trackSelectionParameters = exo.trackSelectionParameters.buildUpon()
            .setTrackTypeDisabled(g.type, false)
            .setOverrideForType(TrackSelectionOverride(g.mediaTrackGroup, 0))
            .build()
        onPicked(g.type, g)
    }
    fun textOff() {
        online?.off?.invoke()
        exo.trackSelectionParameters = exo.trackSelectionParameters.buildUpon()
            .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true)
            .build()
        onPicked(C.TRACK_TYPE_TEXT, null)
    }
    // Même panneau que les réglages et l'édition des chaînes (comme Plex / Google TV) :
    // sections avec icônes à gauche (la vidéo reste visible), choix à droite. S'ouvre sur Sous-titres, le réglage le plus changé.
    var sec by remember { mutableStateOf(startSec.ifEmpty { if (text.isNotEmpty()) "subs" else "audio" }) }
    val navFocus = remember { booleanArrayOf(true) }
    val navItems = buildList {
        // 4 sections (comme Kodi / Plex) : Audio, Sous-titres, Style des sous-titres, Format d'image.
        // Le décalage, la recherche en ligne… sont des lignes au bas de leur section, plus des sections à part.
        add("audio" to "Audio"); add("subs" to "Subtitles")
        add("style" to "Subtitle style")
        if (pic >= 0) add("pic" to "Aspect ratio")
        // Direct sans replay seulement : 0 = arrêté, 1 = lancé (-1 = pas de section).
        if (shift >= 0) add("shift" to "Timeshift")
        add("sleep" to "Sleep timer")
    }
    // Sous-page ouverte dans une section : liste des pistes audio ("alist"), des sous-titres ("slist"), recherche en ligne ("os").
    var sub by remember { mutableStateOf("") }
    // En revenant d'une sous-page, la sélection retourne sur la ligne quittée.
    var backTo by remember { mutableStateOf("") }
    fun openSub(p: String, from: String) { backTo = from; sub = p }
    fun closeSub() { sub = "" }
    // Pistes : audio dans l'ordre du fichier ; sous-titres : Off (0), pistes du fichier, puis OpenSubtitles s'il est actif.
    val selA = audio.indexOfFirst { it.isSelected }
    fun audioLabel(): String {
        if (audio.isEmpty()) return "None"
        val i = selA.coerceAtLeast(0)
        val (m, d) = trackParts(audio[i].getTrackFormat(0), i + 1)
        return (if (d.isNotBlank()) "$m · ${d.substringBefore(" · ")}" else m) + "   ${i + 1}/${audio.size}"
    }
    // Fichier OpenSubtitles téléchargé pour ce titre : toujours dans la liste (même quand une autre piste est choisie).
    val extSaved = online != null && online.saved.value.isNotEmpty()
    val selT = if (extOn) text.size + 1 else text.indexOfFirst { it.isSelected }.let { if (it < 0) 0 else it + 1 }
    val totT = text.size + if (extOn || extSaved) 1 else 0
    fun subLabel(): String {
        val name = when {
            selT == 0 -> "Off"
            extOn && selT == text.size + 1 -> "OpenSubtitles · " + online!!.active.value.substringBefore(" · ")
            else -> trackParts(text[selT - 1].getTrackFormat(0), selT).first
        }
        return "$name   $selT/$totT"
    }
    val snav = SNav(sec, navFocus, navItems, head = {
        Text(tr("Audio & subtitles"), color = Th.sel, fontSize = 20.sp, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis)
    }, focusId = sec, focusGo = true) { sec = it; sub = "" }
    PanelDialogHost(onClose) {
        // Pas de voile gris : la vidéo reste nette à gauche.
        val dw = (androidx.compose.ui.platform.LocalView.current.parent as? androidx.compose.ui.window.DialogWindowProvider)?.window
        SideEffect { dw?.setDimAmount(0f) }
        SNavFrame(snav) {
            key(sec, sub) {
                when {
                    sec == "audio" && sub == "alist" -> PanelShell("Audio track", { closeSub() }, true) {
                        audio.forEachIndexed { i, g ->
                            val (m, d) = trackParts(g.getTrackFormat(0), i + 1)
                            item { PRadio(m, d, g.isSelected, { pick(g); closeSub() }, autoFocus = i == selA.coerceAtLeast(0)) }
                        }
                    }
                    sec == "audio" -> PanelShell("Audio", onClose, false) {
                        item {
                            // OK : la liste des pistes (Gauche reste pour la colonne de gauche, comme partout).
                            PValue("Audio track", audioLabel(), { if (audio.size > 1) openSub("alist", "track") }, autoFocus = backTo != "delay")
                        }
                        item {
                            PValue("Audio delay", if (AudioSync.offsetMs == 0) "Off" else (if (AudioSync.offsetMs > 0) "+" else "") + AudioSync.offsetMs + " ms",
                                { DelayPill.openAudio(ctx); onClose() }, autoFocus = backTo == "delay")
                        }
                        item { NightSwitch(playing = exo.isPlaying) }
                    }
                    sec == "subs" && sub == "slist" -> PanelShell("Subtitles", { closeSub() }, true) {
                        item { PRadio("Off", "", selT == 0, { textOff(); closeSub() }, autoFocus = selT == 0) }
                        text.forEachIndexed { i, g ->
                            val (m, d) = trackParts(g.getTrackFormat(0), i + 1)
                            item { PRadio(m, d, selT == i + 1, { pick(g); closeSub() }, autoFocus = selT == i + 1) }
                        }
                        if (extOn || extSaved) item {
                            PRadio("OpenSubtitles", online!!.saved.value.ifEmpty { online.active.value }, extOn,
                                { if (!extOn) online.restore(); closeSub() }, autoFocus = extOn)
                        }
                    }
                    sec == "subs" && sub == "os" -> {
                        // Recherche à l'ouverture de la page ; OK sur un résultat : téléchargé, affiché, gardé pour la prochaine fois.
                        var res by remember { mutableStateOf<List<OsResult>?>(null) }
                        var err by remember { mutableStateOf("") }
                        var busy by remember { mutableStateOf(false) }
                        // Langue cherchée : vos langues (Settings › Player), ou une autre choisie ici (comme Plex / Kodi).
                        var osLang by remember { mutableStateOf(OpenSubs.lastPick) }
                        var langPage by remember { mutableStateOf(false) }
                        var fromLang by remember { mutableStateOf(false) }
                        LaunchedEffect(osLang) {
                            res = null; err = ""
                            try { res = online!!.search(osLang.takeIf { it.isNotEmpty() }?.let { listOf(it) }) } catch (e: Exception) {
                                if (e is kotlinx.coroutines.CancellationException) throw e
                                err = (e as? OpenSubs.OsError)?.message ?: "OpenSubtitles can't be reached. Check the connection."
                            }
                        }
                        val mine = OpenSubs.langs(ctx).joinToString(", ") { OpenSubs.langName(it) }
                        if (langPage) PanelShell("Subtitle language", { langPage = false; fromLang = true }, true) {
                            item { PRadio("Your languages", mine, osLang.isEmpty(), { osLang = ""; OpenSubs.lastPick = ""; langPage = false; fromLang = true }, autoFocus = osLang.isEmpty()) }
                            LANG_OPTIONS.filter { it.first.isNotEmpty() }.forEach { (code, name) ->
                                item { PRadio(name, "", osLang == code, { osLang = code; OpenSubs.lastPick = code; langPage = false; fromLang = true }, autoFocus = osLang == code) }
                            }
                        } else
                        PanelShell("Search online", { closeSub() }, true) {
                        val r = res
                        item { PValue("Language", if (osLang.isEmpty()) mine else OpenSubs.langName(osLang), { langPage = true }, autoFocus = fromLang || (r != null && r.isEmpty()) || err.isNotEmpty()) }
                        when {
                            err.isNotEmpty() -> item { PInfo(err, error = true) }
                            busy -> item { PInfo("Downloading…") }
                            r == null -> item { PInfo("Searching OpenSubtitles…") }
                            r.isEmpty() -> item { PInfo("No subtitles found in " + (if (osLang.isEmpty()) OpenSubs.langs(ctx).joinToString(" or ") { OpenSubs.langName(it) } else OpenSubs.langName(osLang)) + ".") }
                            else -> r.take(40).forEachIndexed { i, x ->
                                val det = listOfNotNull(
                                    OpenSubs.langName(x.lang),
                                    "${x.downloads} downloads",
                                    if (x.hi) "Hearing impaired" else null,
                                    if (x.machine) "Auto-translated" else null
                                ).joinToString(" · ")
                                item {
                                    // Nom de la version en entier (plus petit), langue et détails dessous.
                                    PRadio(own(x.release), det, false, {
                                        busy = true
                                        osScope.launch {
                                            try { online!!.pick(x); backTo = "track"; sub = "" } catch (e: Exception) {
                                                if (e is kotlinx.coroutines.CancellationException) throw e
                                                err = (e as? OpenSubs.OsError)?.message ?: "Download failed. Try another one."
                                            } finally { busy = false }
                                        }
                                    }, autoFocus = i == 0 && !fromLang, titleSize = 13)
                                }
                            }
                        }
                        }
                    }
                    sec == "subs" -> PanelShell("Subtitles", onClose, false) {
                        item {
                            PValue("Subtitles", subLabel(), { if (totT > 0) openSub("slist", "track") }, autoFocus = backTo == "" || backTo == "track")
                        }
                        if (online != null) item {
                            PValue("Search online", OpenSubs.langs(ctx).joinToString(", ") { it.uppercase() }, { openSub("os", "search") }, autoFocus = backTo == "search")
                        }
                        if (extOn) item {
                            val cur = online!!.delay.value
                            PValue("Subtitle delay", if (cur == 0) "Off" else (if (cur > 0) "+" else "") + "%.1f s".format(cur / 1000f),
                                { DelayPill.openSub(online!!); onClose() }, autoFocus = backTo == "sdelay")
                        }
                    }
                    sec == "pic" -> PanelShell("Aspect ratio", onClose, false) {
                        val subs = listOf("Whole picture, black bars if needed", "Fills the screen, edges cropped", "Fills the screen, picture stretched")
                        listOf("Fit", "Zoom", "Fill").forEachIndexed { i, l ->
                            item { PRadio(l, subs[i], pic == i, { onPic(i) }, autoFocus = pic == i) }
                        }
                    }
                    sec == "sleep" -> PanelShell("Sleep timer", onClose, false) {
                        val on = SleepTimer.choice
                        // Direct : fin du programme (guide). Film, épisode, enregistrement : fin de la vidéo.
                        val endId = if (live) SleepTimer.END else SleepTimer.VIDEO
                        val hasEnd = endId == SleepTimer.VIDEO || progEnd > System.currentTimeMillis() + 60000L
                        fun at(t: Long) = "Stops at " + hm(t)
                        item { PRadio("Off", "", on == SleepTimer.OFF, { SleepTimer.set(SleepTimer.OFF) }, autoFocus = on == SleepTimer.OFF || (on < 0 && !hasEnd)) }
                        if (hasEnd) item {
                            PRadio(if (endId == SleepTimer.END) "At the end of this programme" else "When this video ends",
                                if (endId == SleepTimer.END) at(progEnd) else "The next episode doesn't start", on == endId, { SleepTimer.set(endId, progEnd) }, autoFocus = on == endId)
                        }
                        sleepMinutes()
                    }
                    sec == "shift" -> PanelShell("Timeshift", onClose, false) {
                        item {
                            PItem(
                                if (shift == 1) "Stop timeshift" else "Start timeshift",
                                if (shift == 1) "Back to what's on now" else "Pause and go back from now on",
                                { onShift(); onClose() }, autoFocus = true
                            )
                        }
                        item { PInfo("It stops when you change channel or leave the player.") }
                    }
                    else -> PanelShell("Subtitle style", onClose, false) {
                        item { PSwitch("Large subtitles", "", SubStyle.size == 2, { SubStyle.size = if (SubStyle.size == 2) 1 else 2; SubStyle.save(ctx) }, autoFocus = true) }
                        item { PHeader("Position") }
                        SubStyle.POS.forEachIndexed { i, l ->
                            item { PRadio(l, "", SubStyle.pos == i, { SubStyle.pos = i; SubStyle.save(ctx) }) }
                        }
                        item { PHeader("Background") }
                        SubStyle.BGS.forEachIndexed { i, l ->
                            item { PRadio(l, "", SubStyle.bg == i, { SubStyle.bg = i; SubStyle.save(ctx) }) }
                        }
                    }
                }
            }
        }
    }
}

// Libellé court d'une piste : langue en gros, détails (VFI, Forced, 5.1…) en petit dessous.
fun trackParts(f: androidx.media3.common.Format, n: Int): Pair<String, String> {
    val lang = f.language
    val ln = if (lang != null && lang != "und") Locale(lang).getDisplayLanguage(Lang.loc).replaceFirstChar { it.uppercase() } else ""
    val raw = (f.label ?: "").trim()
    val main = ln.ifBlank { raw.ifBlank { "Track $n" } }
    val det = ArrayList<String>()
    if (raw.isNotBlank() && !raw.equals(main, true)) det.add(raw)
    val ch = when (f.channelCount) { 1 -> "Mono"; 2 -> "Stereo"; 6 -> "5.1"; 8 -> "7.1"; else -> if (f.channelCount > 2) "${f.channelCount} ch" else "" }
    if (ch.isNotBlank() && !raw.contains(ch, true)) det.add(ch)
    if (f.selectionFlags and C.SELECTION_FLAG_FORCED != 0 && !raw.contains("forced", true)) det.add("Forced")
    if (f.roleFlags and C.ROLE_FLAG_DESCRIBES_VIDEO != 0) det.add("Audio description")
    if (f.roleFlags and C.ROLE_FLAG_DESCRIBES_MUSIC_AND_SOUND != 0) det.add("SDH")
    return Pair(main, det.joinToString(" · "))
}

// ---------------------------------------------------------------------------
// Options d'une chaîne : Add to category / Move / Edit channel / Show-Hide
// ---------------------------------------------------------------------------
// Écran partagé "choisir dans une liste" : langues, mémoire tampon, décalage horaire, heures d'enregistrement…
@Composable
fun <T> PickList(
    title: String, options: List<Pair<T, String>>, current: T,
    onPick: (T) -> Unit, onBack: () -> Unit,
    backEnabled: Boolean = true, sub: (T) -> String = { "" }
) {
    PanelShell(
        title, onBack, backEnabled, actions = { PButton("Back", onBack) },
        scrollTo = options.indexOfFirst { it.first == current }.coerceAtLeast(0)
    ) {
        items(options.size) { i ->
            val (v, name) = options[i]
            PRadio(name, sub(v), v == current, { onPick(v) }, autoFocus = v == current)
        }
    }
}

// Enregistrement : début (positif = minutes avant, négatif = minutes après), fin (positif = après, négatif = avant).
val REC_START_OPTIONS: List<Int> = listOf(15, 10, 5, 2, 1, 0, -1, -2, -5, -10, -15)
val REC_STOP_OPTIONS: List<Int> = listOf(-15, -10, -5, -2, -1, 0, 1, 2, 5, 10, 15, 30, 60)
fun recStartLabel(m: Int): String = when { m == 0 -> "On time"; m > 0 -> "$m min before"; else -> "${-m} min after" }
fun recStopLabel(m: Int): String = when { m == 0 -> "On time"; m > 0 -> "$m min after"; else -> "${-m} min before" }

val BUF_OPTIONS: List<Pair<String, String>> = listOf("5" to "5 Seconds", "10" to "10 Seconds", "20" to "20 Seconds", "30" to "30 Seconds", "60" to "60 Seconds")
val LANG_OPTIONS: List<Pair<String, String>> = listOf(
    "" to "Not set", "en" to "English", "fr" to "French", "es" to "Spanish", "ar" to "Arabic", "de" to "German", "it" to "Italian",
    "pt" to "Portuguese", "nl" to "Dutch", "ca" to "Catalan", "tr" to "Turkish", "ru" to "Russian", "pl" to "Polish",
    "ro" to "Romanian", "el" to "Greek", "sv" to "Swedish", "da" to "Danish", "no" to "Norwegian", "fi" to "Finnish",
    "cs" to "Czech", "hu" to "Hungarian", "he" to "Hebrew", "fa" to "Persian", "hi" to "Hindi", "zh" to "Chinese", "ja" to "Japanese"
)
fun langLabel(code: String): String = LANG_OPTIONS.firstOrNull { it.first == code }?.second ?: code
val SHIFT_OPTIONS: List<Int> = (-24..28).map { it * 30 }
// Décalage du replay : "-2 min (earlier)", "+3 min (later)".
fun rshiftLabel(m: Int): String = if (m == 0) "As in the guide" else if (m < 0) "$m min (earlier)" else "+$m min (later)"

fun shiftLabel(m: Int): String = if (m == 0) "Default" else (if (m < 0) "-" else "+") + "%02d:%02d".format(Math.abs(m) / 60, Math.abs(m) % 60)

// Rangée « Recent channels » de l'accueil : ses actions s'ajoutent au menu rapide (posées juste avant de l'ouvrir).
object ChQuick { var remove: (() -> Unit)? = null; var clear: (() -> Unit)? = null; var home = false }   // home : cartes de l'accueil (pas d'« Other version »)

@Composable
fun ChannelEditor(
    id: Int, all: List<Channel>, cfg: Cfg, guide: List<GuideCh>,
    onCfg: (Cfg) -> Unit, nowTitle: String = "", now: Prog? = null, onVersion: ((Channel) -> Unit)? = null,
    quick: Boolean = true,   // false (réglages > Channels) : on ouvre directement « Edit channel »
    startPage: String = "",  // "ver" : ouvert sur « Other version » (bouton Versions du mini lecteur) ; Retour ferme
    onClose: () -> Unit
) {
    // Déplacements (Move up / Move down) : appliqués ici tout de suite, et à toute l'app 0,8 s après le dernier appui. Avant, chaque
    // appui refaisait la liste complète des chaînes et tous les écrans derrière : le glissement saccadait.
    var draft by remember { mutableStateOf<List<Channel>?>(null) }
    val all = draft ?: all
    val cfg = remember(cfg, draft) { draft?.let { d -> cfg.copy(order = d.map { it.id }) } ?: cfg }
    val send = onCfg
    val close = onClose
    val onCfg: (Cfg) -> Unit = { g -> draft = null; send(g) }
    val commit by rememberUpdatedState<() -> Unit>({ if (draft != null) onCfg(cfg) })
    val onClose: () -> Unit = { commit(); close() }
    LaunchedEffect(draft) { if (draft != null) { delay(800); commit() } }
    DisposableEffect(Unit) { onDispose { commit() } }
    fun setDraft(order: List<Int>) { val by = all.associateBy { it.id }; draft = order.mapNotNull { by[it] } }
    val e = all.firstOrNull { it.id == id } ?: return
    // Menu rapide (comme TiviMate / Google TV) : les actions courantes d'abord, la configuration derrière « Edit channel ».
    val recRemove = remember { ChQuick.remove }
    val recClear = remember { ChQuick.clear }
    val fromHome = remember { ChQuick.home }
    DisposableEffect(Unit) { onDispose { ChQuick.remove = null; ChQuick.clear = null; ChQuick.home = false } }
    var quickAt by remember { mutableStateOf("") }
    // Autres versions de cette chaîne (SD / HD / FHD…, masquées comprises).
    // Calculées en arrière-plan : le menu s'ouvre tout de suite (avant : l'appli restait bloquée plusieurs secondes).
    var vers by remember { mutableStateOf<List<Channel>>(emptyList()) }
    LaunchedEffect(e.id, all, cfg.catCountry) {
        // Chaînes « Only in Football » : jamais proposées comme version d'une chaîne normale.
        if (onVersion != null && !fromHome) vers = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) { Versions.of(e, all, cfg).filter { e.cat in cfg.footOnly || it.cat !in cfg.footOnly } }
    }
    // Les sections sont dans la colonne de gauche (comme les réglages) ; on s'ouvre sur "Edit channel".
    var page by remember { mutableStateOf(startPage.ifEmpty { if (quick) "quick" else "edit" }) }
    val navFocus = remember { booleanArrayOf(true) }
    var navAt by remember { mutableStateOf("edit") }
    val navFoc = remember { NavFoc() }
    // Contrôle parental refermé pendant qu'on modifiait la chaîne : le panneau se ferme.
    LaunchedEffect(Lock.tick) { if (Lock.needSet && page !in setOf("quick", "ver", "clearrec")) onClose() }
    // « Edit channel » : au retour d'une de ses pages (EPG ID, logo, nom…), la sélection revient sur la ligne quittée.
    val editMem = remember { PMem { "edit" } }
    var catNew by remember { mutableStateOf(false) }   // Category : retour de « New category » sans enregistrer
    // Mode "placer" : les chaînes cochées vont juste après la chaîne choisie (null = tout en haut).
    var placing by remember { mutableStateOf(false) }
    var text by remember { mutableStateOf("") }
    val picked = remember { mutableStateListOf<Int>() }
    var showDel by remember { mutableStateOf(false) }
    // Chaîne qu'on vient de rétablir : la sélection la suit dans la liste.
    var restoredId by remember { mutableStateOf(Int.MIN_VALUE) }
    var showHid by remember { mutableStateOf(false) }
    val lctx = LocalContext.current
    var lpaths by remember { mutableStateOf<List<String>?>(null) }
    var lerr by remember { mutableStateOf("") }
    LaunchedEffect(page) {
        if (page == "logosearch" && lpaths == null) {
            try { lpaths = LogoDb.paths(lctx, false) } catch (ex: Exception) {
                if (ex is kotlinx.coroutines.CancellationException) throw ex
                lerr = ex.message ?: "Download failed"
            }
        }
    }
    // Recherche de logos : 0,3 s après la dernière lettre et en arrière-plan (comme Google TV) ; le clavier ne rame plus.
    // Les anciens résultats restent affichés jusqu'aux nouveaux ; null = première recherche en cours.
    var logoRes by remember { mutableStateOf<List<Pair<String, String>>?>(null) }
    LaunchedEffect(lpaths, text, page) {
        val lp = lpaths
        if (page != "logosearch" || lp == null) return@LaunchedEffect
        if (logoRes != null) delay(300)
        val q = text
        logoRes = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) { LogoDb.search(lp, q) }
    }
    // Seulement les catégories visibles (au moins une chaîne affichée) + les catégories créées + la catégorie actuelle
    val cats = (all.filter { !it.hidden }.map { it.cat } + cfg.cats + e.cat).distinct()

    fun upd(f: (Ov) -> Ov) {
        onCfg(cfg.copy(ov = cfg.ov + (id to f(cfg.ov[id] ?: Ov()))))
    }
    // Retour : sous-page -> sa section ; Move -> la colonne des sections (sur Move) ; section -> fermer.
    fun toNav(at: String) { navAt = at; navFocus[0] = true; page = "edit" }
    fun back() {
        when {
            page == "move" && placing -> placing = false
            page == "move" -> toNav("move")
            page in listOf("rename", "logo", "epgtxt", "epg", "logosearch", "shift", "rshift") -> page = "edit"
            page == "newcat" -> { catNew = true; page = "cat" }
            page == "bulkcat" -> page = "move"
            page == "bulknew" -> page = "bulkcat"
            // Côté droit d'une section : d'abord la colonne de gauche.
            page in listOf("edit", "cat", "vis") && navFoc.toNav() -> { }
            page == "quick" || !quick || (page == "ver" && startPage == "ver") -> onClose()
            // Retour du menu rapide : sur la ligne quittée (Other version / Edit channel).
            page == "ver" -> { quickAt = "ver"; page = "quick" }
            page == "clearrec" -> { quickAt = "clearrec"; page = "quick" }
            else -> { quickAt = "edit"; page = "quick" }
        }
    }
    // Section active dans la colonne de gauche, d'après la page.
    val sec = when (page) {
        "cat", "newcat" -> "cat"
        "move", "bulkcat", "bulknew" -> "move"
        "vis" -> "vis"
        else -> "edit"
    }
    fun open(p: String, init: String) {
        text = init
        page = p
    }
    // Déplace toutes les chaînes cochées (ou la chaîne courante) d'un cran.
    fun moveSel(dir: Int) {
        val ids = (if (picked.isEmpty()) listOf(e.id) else picked.toList())
        val order = all.map { it.id }.toMutableList()
        val sel = ids.toSet()
        val catOf = HashMap<Int, String>(all.size * 2)
        // Chaînes masquées non affichées : on les saute, sinon "Move up" semble ne rien faire.
        for (c in all) catOf[c.id] = if (c.hidden && !showHid && c.id != e.id) "\u0000" else c.cat
        val seq = if (dir < 0) order.indices else order.indices.reversed()
        for (i in seq) {
            if (order[i] !in sel) continue
            val cat = catOf[order[i]]
            var j = i + dir
            while (j in order.indices && catOf[order[j]] != cat) j += dir
            if (j !in order.indices || order[j] in sel) continue
            val t = order[i]; order[i] = order[j]; order[j] = t
        }
        setDraft(order)
    }
    fun placeAfter(targetId: Int?) {
        val sel = picked.toSet()
        val cat = e.cat
        val inCat = all.filter { it.cat == cat }.map { it.id }
        val moved = inCat.filter { it in sel }
        val rest = inCat.filter { it !in sel }
        val at = if (targetId == null) -1 else rest.indexOf(targetId)
        val newCat = rest.take(at + 1) + moved + rest.drop(at + 1)
        var k = 0
        val order = all.map { if (it.cat == cat) newCat[k++] else it.id }
        onCfg(cfg.copy(order = order))
        placing = false
    }
    fun moveEdge(top: Boolean) {
        val sel = (if (picked.isEmpty()) listOf(e.id) else picked.toList()).toSet()
        val cat = e.cat
        val inCat = all.filter { it.cat == cat }.map { it.id }
        val moved = inCat.filter { it in sel }
        val rest = inCat.filter { it !in sel }
        val newCat = if (top) moved + rest else rest + moved
        var k = 0
        val order = all.map { if (it.cat == cat) newCat[k++] else it.id }
        onCfg(cfg.copy(order = order))
    }

    // Colonne de gauche : en-tête de la chaîne (picon + nom + catégorie) et les sections.
    // Sur Move (sauf "placer"), la colonne montre les outils à la place.
    val pside = PSide("Channel") { compact -> ChanSideCard(e, now, compact) }
    val navItems = listOf("edit" to "Edit channel", "cat" to "Category", "move" to "Move", "vis" to "Show / Hide")
    val snav = SNav(sec, navFocus, navItems, head = { ChanHead(e) }, focusId = navAt, foc = navFoc) { id ->
        navAt = id
        when (id) {
            "find" -> { PicFind.title = nowTitle; onClose() }
            "move" -> { picked.clear(); picked.add(e.id); placing = false; page = "move" }
            else -> page = id
        }
    }
    PanelDialogHost({ back() }) {
        val noNav = (page == "move" && !placing) || page == "quick" || page == "ver" || page == "clearrec"
        CompositionLocalProvider(LocalPSide provides pside, LocalEdgeScroll provides false, LocalSNav provides (if (noNav) null else snav)) {
        when (page) {
            "quick" -> PanelShell("Options", { back() }, false) {
                val isFav = e.id in Favs.ids
                val first = quickAt.isEmpty()
                item { PItem(if (isFav) "Remove from Favorites" else "Add to Favorites", "", { Favs.toggle(lctx, e.id) },
                    autoFocus = first, leading = { f -> VMenuIcon(if (isFav) "remove" else "add", f) }) }
                // Enregistrer ce qui passe en ce moment (sans guide : 2 heures, à arrêter quand on veut).
                item {
                    val on = remember(Dvr.tick) {
                        loadRecs(lctx).firstOrNull { it.kind == "rec" && it.chId == e.id && (it.state == "recording" || (it.state == "scheduled" && now != null && it.id == "${e.id}_${now.start}_rec")) }
                    }
                    PItem(
                        if (on != null) "Stop recording" else "Record",
                        if (on != null) "What is already recorded is kept" else if (now != null) "Starts now, until ${hm(now.stop)}" else "Starts now, for 2 hours",
                        {
                            var ok = true
                            if (on != null) Dvr.unrec(lctx, on.id)
                            else {
                                val t = System.currentTimeMillis()
                                val p = now?.takeIf { it.stop > t } ?: Prog(niceName(e.name), "", "", "", t, t + 2 * 3600_000L)
                                ok = Dvr.startNow(lctx, e, p, cfg)
                            }
                            if (ok) android.widget.Toast.makeText(lctx, tr(if (on != null) "Recording stopped" else "Recording started"), android.widget.Toast.LENGTH_SHORT).show()
                            onClose()
                        },
                        leading = { f -> VMenuIcon(if (on != null) "stop" else "rec", f) }
                    )
                }
                if (vers.isNotEmpty()) item { PItem("Other version", "", { page = "ver" }, autoFocus = quickAt == "ver", leading = { f -> VMenuIcon("versions", f) }) }
                if (nowTitle.isNotBlank()) item { PItem("Find better picture", "", { PicFind.title = nowTitle; onClose() }, leading = { f -> VMenuIcon("image", f) }) }
                val rr = recRemove
                if (rr != null) item { PItem("Remove from Recent channels", "", { onClose(); rr() }, leading = { f -> VMenuIcon("remove", f) }) }
                if (recClear != null) item { PItem("Clear Recent channels", "", { page = "clearrec" }, autoFocus = quickAt == "clearrec", leading = { f -> VMenuIcon("clear", f) }) }
                item { PItem("Edit channel", "", { Lock.gate(Lock.needSet) { navAt = "edit"; navFocus[0] = true; page = "edit" } }, autoFocus = quickAt == "edit", leading = { f -> VMenuIcon("list", f) }) }
            }
            "clearrec" -> PanelShell("Clear Recent channels?", { back() }, false) {
                item { PItem("Yes, clear the row", "", { val c = recClear; onClose(); c?.invoke() }, leading = { f -> VMenuIcon("clear", f) }) }
                item { PItem("No, keep it", "", { back() }, autoFocus = true, leading = { f -> VMenuIcon("restart", f) }) }
            }
            // Lignes de hauteurs différentes : toute la liste glisse (comme Player / Sparkle) ; la sélection ne peut plus se perdre en remontant.
            // Autres versions : OK la lance tout de suite, sous cette chaîne (numéro, nom et guide gardés).
            // Le choix reste (zapping, accueil, guide, Multiview, après redémarrage) jusqu'à « Original version ».
            "ver" -> PanelShell("Other version", { back() }, false) {
                val inUse = cfg.ov[e.id]?.src ?: 0
                if (inUse != 0) item { PItem("Original version", "Your provider's usual stream", { onVersion?.invoke(e); onClose() }, icon = e.icon) }
                items(vers.size) { i ->
                    val v = vers[i]
                    val q = Versions.quality(v.name)
                    val on = inUse == v.id
                    PItem(own(niceName(v.name)), listOfNotNull(if (on) "In use" else null, q.ifBlank { null }, if (v.hidden) "Hidden" else null, own(v.cat)).joinToString(" · "),
                        { onVersion?.invoke(v); onClose() }, icon = e.icon.ifBlank { v.icon }, autoFocus = on)     // même chaîne, même logo
                }
            }
            "edit" -> CompositionLocalProvider(LocalGlide provides true, LocalPMem provides editMem) { PanelShell("Edit channel", { back() }, false) {
                // Favoris : dans le menu rapide ; ici seulement depuis les réglages (pas de menu rapide).
                val isFav = e.id in Favs.ids
                // Favoris : seulement dans le menu rapide (plus en tête d'Edit channel).
                item { PItem("Rename", own(niceName(e.name)), { open("rename", niceName(e.name)) }, autoFocus = true) }
                item { PItem("Change logo (URL)", if (e.icon.isBlank()) "None" else own(e.icon), { open("logo", e.icon) }, icon = e.icon) }
                item { PItem("Search logo (tv-logos)", "Find a logo by name on GitHub", { open("logosearch", searchName(e.name, all)) }) }
                item { PItem("Change EPG ID", if (e.epgId == NO_GUIDE) "No guide (removed for this channel)" else own(e.epgId).takeIf { e.epgId.isNotBlank() } ?: "None", { open("epg", searchName(e.name, all)) }) }
                item { PItem("Shift EPG time", shiftLabel(cfg.epgShift[e.epgId] ?: 0), { if (e.epgId.isNotBlank()) page = "shift" }) }
                // Chaîne avec replay : début des replays avancé ou retardé (flux décalé par rapport au guide).
                if (Catchup.liveOk(e)) item { PItem("Replay start", rshiftLabel(Catchup.shift(e.id)), { page = "rshift" }) }
                item { PSwitch("Invert logotype colors", "", e.invert, { upd { it.copy(inv = !e.invert) } }) }
                if (isFav) {
                    // Ordre des favoris (seulement entre ceux du pays affiché).
                    val within = if (cfg.country.isEmpty()) all else filterCountry(all, cfg.country, cfg)
                    item { PItem("Move up in Favorites", "", { Favs.move(lctx, e.id, -1, within) }) }
                    item { PItem("Move down in Favorites", "", { Favs.move(lctx, e.id, 1, within) }) }
                }
                item { PItem("Reset this channel", "", { onCfg(cfg.copy(ov = cfg.ov - e.id)) }) }
            } }
            "move" -> {
                val list = all.filter { it.cat == e.cat && (showHid || !it.hidden || it.id == e.id) }
                if (placing) {
                    val rest = list.filter { it.id !in picked }
                    val firstTick = list.indexOfFirst { it.id in picked }
                    val anchor = if (firstTick > 0) list.take(firstTick).lastOrNull { it.id !in picked }?.id else null
                    PanelShell(
                        "Place ${picked.size} channel(s) under…", { placing = false }, false,
                        scrollTo = 1 + rest.indexOfFirst { it.id == anchor }.coerceAtLeast(-1) + 1,
                        actions = { PButton("Cancel", { placing = false }) }
                    ) {
                        item { PInfo("Go to the channel you want them under, then press OK. Back = cancel.") }
                        item { PItem("At the top of ${e.cat}", "", { placeAfter(null) }, autoFocus = anchor == null) }
                        items(rest, key = { it.id }) { c ->
                            PItem(own(niceName(c.name)), "Place the ${picked.size} ticked channel(s) under this one", { placeAfter(c.id) }, autoFocus = c.id == anchor)
                        }
                    }
                } else {
                val selIdx = list.indexOfFirst { it.id in picked }.let { if (it >= 0) it else list.indexOfFirst { c -> c.id == e.id } }
                PanelShell(
                    "Move (${e.cat})", { back() }, false,
                    scrollTo = 1 + list.indexOfFirst { it.id == e.id }.coerceAtLeast(0),
                    follow = cfg.order, followIndex = if (selIdx >= 0) selIdx + 1 else -1,
                    sideTools = true,
                    actions = {
                        PButton("Place under…", { if (picked.isEmpty()) picked.add(e.id); placing = true })
                        PButton("Move up", { moveSel(-1) })
                        PButton("Move down", { moveSel(1) })
                        PButton("To top", { moveEdge(true) })
                        PButton("To bottom", { moveEdge(false) })
                        PButton("To category", { if (picked.isEmpty()) picked.add(e.id); page = "bulkcat" })
                        PButton(if (showHid) "Hide hidden" else "Show hidden", { showHid = !showHid })
                        PButton("Select all", { list.forEach { if (it.id !in picked) picked.add(it.id) } })
                        PButton("Clear", { picked.clear() })
                    }
                ) {
                    item { PInfo("OK = tick (${picked.size} ticked) · Left = tools") }
                    items(list, key = { it.id }) { c ->
                        Box(Modifier.flip(LocalPanelList.current, c.id, c.id in picked || (picked.isEmpty() && c.id == e.id))) {
                            PSwitch(
                                own(niceName(c.name)), if (c.hidden) "Hidden" else "", c.id in picked,
                                { if (c.id in picked) picked.remove(c.id) else picked.add(c.id) },
                                autoFocus = c.id == e.id
                            )
                        }
                    }
                }
                }
            }
            "vis" -> {
                val list = all.filter { it.cat == e.cat }
                val del = if (showDel) DeletedChans.list.filter { it.cat == e.cat } else emptyList()
                val nDel = DeletedChans.list.count { it.cat == e.cat }
                // Une chaîne rétablie quitte la liste des supprimées : la sélection passe avant à sa voisine (suivante, sinon précédente),
                // pour en rétablir plusieurs de suite. Sinon elle disparaissait avec la ligne et partait dans la colonne de gauche.
                val visReqs = remember { HashMap<Int, FocusRequester>() }
                fun toNeighbour(c: Channel): Boolean {
                    val i = del.indexOfFirst { it.id == c.id }
                    for (n in listOfNotNull(del.getOrNull(i + 1), del.getOrNull(i - 1), list.lastOrNull()))
                        try { visReqs[n.id]?.let { it.requestFocus(); return true } } catch (ex: Exception) { }
                    return false
                }
                PanelShell(
                    "Show / Hide (${e.cat})", { back() }, false,
                    scrollTo = 2 + (if (nDel > 0) 1 else 0) + list.indexOfFirst { it.id == e.id }.coerceAtLeast(0)
                ) {
                    // Actions groupées en tête de liste (la colonne de gauche garde les sections).
                    item { PItem("Show all", "Every channel of ${e.cat}", { onCfg(cfg.copy(ov = setOvMany(cfg.ov, list) { it.copy(hidden = false) })) }) }
                    item { PItem("Hide all", "", { onCfg(cfg.copy(ov = setOvMany(cfg.ov, list) { it.copy(hidden = true) })) }) }
                    if (nDel > 0) item { PItem(if (showDel) "Hide deleted" else "Show deleted ($nDel)", "", { showDel = !showDel }) }
                    items(list, key = { it.id }) { c ->
                        Box(Modifier.focusRequester(visReqs.getOrPut(c.id) { FocusRequester() })) { PSwitch(
                            own(niceName(c.name)), "", !c.hidden,
                            { onCfg(cfg.copy(ov = cfg.ov + (c.id to (cfg.ov[c.id] ?: Ov()).copy(hidden = !c.hidden)))) },
                            autoFocus = c.id == e.id || c.id == restoredId
                        ) }
                    }
                    // Chaînes supprimées : les activer les rétablit (visibles, dans cette catégorie).
                    items(del, key = { "d" + it.id }) { c ->
                        Box(Modifier.focusRequester(visReqs.getOrPut(c.id) { FocusRequester() })) { PSwitch(
                            own(niceName(c.name)), "Deleted · switch on to bring it back", false,
                            { restoredId = if (toNeighbour(c)) Int.MIN_VALUE else c.id; onCfg(cfg.copy(
                                deleted = cfg.deleted.filter { it != c.id },
                                ov = cfg.ov + (c.id to (cfg.ov[c.id] ?: Ov()).copy(hidden = false))
                            )) }
                        ) }
                    }
                }
            }
            "rename", "logo", "epgtxt", "newcat" -> {
                val label = when (page) {
                    "rename" -> "Channel name"
                    "logo" -> "Logo / picon URL"
                    "epgtxt" -> "EPG ID (XMLTV identifier)"
                    else -> "New category"
                }
                PanelShell(
                    label, { back() }, false,
                    actions = {
                        PButton("Save", {
                            val v = text.trim()
                            when (page) {
                                "rename" -> upd { o -> o.copy(name = v) }
                                "logo" -> upd { o -> o.copy(logo = v) }
                                "epgtxt" -> upd { o -> o.copy(epg = v) }
                                else -> if (v.isNotBlank()) {
                                    val g = withCountry(cfg.copy(cats = (cfg.cats + v).distinct()), v)
                                    onCfg(g.copy(ov = g.ov + (id to (g.ov[id] ?: Ov()).copy(cat = v)), order = orderToCat(all, setOf(id), v)))
                                }
                            }
                            catNew = false
                            page = if (page == "newcat") "cat" else "edit"
                        })
                        PButton("Cancel", { back() })
                    }
                ) {
                    item { PInput(label, text, { text = it }, autoFocus = true) }
                }
            }
            "epg" -> {
                // Noms et ID du guide préparés une fois, sans accents ni majuscules ("atlantico" trouve "Atlántico").
                val gNorm = remember(guide) { guide.map { Triple(searchNorm(it.name), searchNorm(it.id), looseKey(it.name)) } }
                val res = remember(text, gNorm) {
                    val t = searchNorm(text.trim())
                    if (t.isEmpty()) guide.take(40)
                    else {
                        val k = looseKey(t)
                        guide.indices.filter { val g = gNorm[it]; g.first.contains(t) || g.second.contains(t) || (k.isNotEmpty() && g.third.contains(k)) }
                            .take(40).map { guide[it] }
                    }
                }
                PanelShell(
                    "Search the guide", { back() }, false,
                    actions = {
                        PButton("Type ID", { open("epgtxt", e.epgId) })
                        PButton("Back", { page = "edit" })
                    }
                ) {
                    item { PInput("Name or ID", text, { text = it }, autoFocus = true) }
                    if (guide.isEmpty()) {
                        item { PInfo("No guide loaded: add one in Settings > Guides.") }
                    }
                    items(res) { g ->
                        PItem(
                            own(if (g.name.isBlank()) g.id else g.name), own(g.id),
                            { upd { o -> o.copy(epg = g.id) }; page = "edit" },
                            icon = g.icon
                        )
                    }
                }
            }
            "cat" -> PanelShell("Category", { back() }, false, scrollTo = if (catNew) 0 else 1 + cats.indexOf(e.cat).coerceAtLeast(0)) {
                item { PItem("New category", "", { open("newcat", "") }, autoFocus = catNew) }
                items(cats) { cat ->
                    PItem(own(cat), if (cat == e.cat) "Current category" else "", {
                        if (cat != e.cat) onCfg(cfg.copy(ov = cfg.ov + (id to (cfg.ov[id] ?: Ov()).copy(cat = cat)), order = orderToCat(all, setOf(id), cat)))
                    }, autoFocus = !catNew && cat == e.cat)
                }
            }
            "shift" -> PickList(
                "Shift EPG time", SHIFT_OPTIONS.map { it to shiftLabel(it) }, cfg.epgShift[e.epgId] ?: 0,
                { m -> onCfg(cfg.copy(epgShift = if (m == 0) cfg.epgShift - e.epgId else cfg.epgShift + (e.epgId to m))); page = "edit" },
                { page = "edit" }, backEnabled = false, sub = { m -> if (m == 0) "Applies to every channel using this EPG ID" else "" }
            )
            "rshift" -> PickList(
                "Replay start", (-5..5).map { it to rshiftLabel(it) }, Catchup.shift(e.id),
                { m -> Catchup.setShift(lctx, e.id, m); page = "edit" },
                { page = "edit" }, backEnabled = false,
                sub = { m -> if (m < 0) "Replay opens earlier: use it if the show has already started" else if (m > 0) "Replay opens later: skips the end of the previous show" else "Starts at the guide's time" }
            )
            "logosearch" -> PanelShell("Search logo", { page = "edit" }, false, actions = { PButton("Back", { page = "edit" }) }) {
                item { PInput("Channel name", text, { text = it }, autoFocus = true) }
                if (lpaths == null) item { PInfo(if (lerr.isBlank()) "Loading the logo list..." else "Failed: $lerr") }
                else if (logoRes == null) item { PInfo("Searching...") }
                else if (logoRes!!.isEmpty()) item { PInfo("No logo found. Try a shorter name.") }
                else items(logoRes!!) { r ->
                    PItem(own(r.first), "", { upd { o -> o.copy(logo = r.second) }; page = "edit" }, icon = r.second)
                }
            }
            "bulkcat" -> PanelShell("Add ${picked.size} channel(s) to a category", { page = "move" }, false, actions = { PButton("Back", { page = "move" }) }) {
                item { PItem("New category", "", { text = ""; page = "bulknew" }, autoFocus = true) }
                items(cats) { cat ->
                    PItem(own(cat), "", {
                        val ids = picked.toSet()
                        onCfg(cfg.copy(ov = setOvMany(cfg.ov, all.filter { it.id in ids }) { it.copy(cat = cat) }, order = orderToCat(all, ids, cat)))
                        picked.clear()
                        onClose()
                    })
                }
            }
            "bulknew" -> PanelShell("New category", { page = "bulkcat" }, false, actions = {
                PButton("Save", {
                    val v = text.trim()
                    if (v.isNotBlank()) {
                        val ids = picked.toSet()
                        val g = withCountry(cfg.copy(cats = (cfg.cats + v).distinct()), v)
                        onCfg(g.copy(ov = setOvMany(g.ov, all.filter { it.id in ids }) { it.copy(cat = v) }, order = orderToCat(all, ids, v)))
                        picked.clear()
                        onClose()
                    }
                })
                PButton("Cancel", { page = "bulkcat" })
            }) {
                item { PInput("New category", text, { text = it }, autoFocus = true) }
            }
            else -> page = "edit"
        }
        }
    }
}

// Minuterie de sommeil : les durées, les mêmes dans le lecteur et dans les réglages.
private fun LazyListScope.sleepMinutes() {
    val on = SleepTimer.choice
    SleepTimer.MINUTES.forEach { m ->
        item { PRadio(if (m < 60) "$m minutes" else if (m % 60 == 0) (if (m == 60) "1 hour" else "${m / 60} hours") else "${m / 60} h ${m % 60} min",
            if (on == m) "Stops at " + hm(SleepTimer.at) else "", on == m, { SleepTimer.set(m) }, autoFocus = on == m) }
    }
    item { PInfo("The sound fades out and the screen goes black. The device then goes to sleep by itself. A recording continues.") }
}

// Réglages > Parental lock. Le code est demandé d'abord si l'app est verrouillée (les réglages ont pu rester libres).
@Composable
private fun LockPage(cfg: Cfg, onCfg: (Cfg) -> Unit, back: () -> Unit, go: (String) -> Unit) {
    val ctx = LocalContext.current
    remember { VodPrefs.load(ctx); 0 }
    var vod by remember { mutableStateOf<Pair<Int, Int>?>(null) }
    LaunchedEffect(VodPrefs.lockCats) {
        val s = vodCatList(ctx, "series", cfg).count { it.first in VodPrefs.lockCats }
        val m = vodCatList(ctx, "movie", cfg).count { it.first in VodPrefs.lockCats }
        vod = m to s
    }
    fun n(k: Int?) = if (k == null) "" else if (k == 0) "None locked" else "$k locked"
    PanelShell("Parental lock", back) {
        if (Lock.need) {
            item(key = "main") { PItem("Enter the code", "To see and change what is locked", { Lock.gate(true) { } }, autoFocus = true) }
            return@PanelShell
        }
        item(key = "main") {
            PSwitch("Parental lock", if (Lock.on) "" else "A 4-digit code for what children shouldn't see", Lock.on, { if (Lock.on) Lock.off(ctx) else Lock.create { } }, autoFocus = true)
        }
        if (!Lock.on) {
            item { PInfo("You choose the code, then the categories to lock. They disappear from every screen until the code is typed.") }
            return@PanelShell
        }
        item { PItem("Change the code", "", { Lock.create { } }) }
        item { PHeader("What is locked") }
        item { PSwitch("Settings", "And hiding, renaming or moving channels", Lock.sets, { Lock.setSets(ctx, !Lock.sets) }) }
        item { PValue("Channel categories", n(cfg.lockCats.size), { go("lock_tv") }) }
        item { PValue("Movie categories", n(vod?.first), { go("lock_mv") }) }
        item { PValue("Series categories", n(vod?.second), { go("lock_sr") }) }
        item { PItem("Lock now", "Automatic when you leave the app or the device sleeps", { Lock.close() }) }
        item { PInfo("Code forgotten: clear the app's data in the device settings, then restore your backup. The code is never in a backup.") }
    }
}

// Liste de catégories à verrouiller : interrupteur allumé = verrouillée.
@Composable
private fun LockList(title: String, l: List<Triple<String, String, String>>?, on: Set<String>, empty: String, back: () -> Unit, set: (String, Boolean) -> Unit) {
    PanelShell(title, back) {
        if (l == null) item { PInfo("Loading…") }
        else if (l.isEmpty()) item { PInfo(empty.ifEmpty { "None locked" }) }
        else {
            item { PInfo("On = locked, a code is needed to see it.") }
            items(l.size) { i -> val (k, name, co) = l[i]; PSwitch(own(name), co, k in on, { set(k, k !in on) }, autoFocus = i == 0) }
        }
    }
}

// ---------------------------------------------------------------------------
// Options d'une catégorie : Move / Edit category / Show-Hide
// ---------------------------------------------------------------------------
@Composable
fun CategoryEditor(
    cat: String, all: List<Channel>, cfg: Cfg,
    onCfg: (Cfg) -> Unit, onClose: () -> Unit
) {
    // Déplacements (Move up / Move down) : appliqués ici tout de suite, et à toute l'app 0,8 s après le dernier appui. Avant, chaque
    // appui refaisait la liste complète des chaînes et tous les écrans derrière : le glissement saccadait.
    var draft by remember { mutableStateOf<List<Channel>?>(null) }
    val all = draft ?: all
    val cfg = remember(cfg, draft) { draft?.let { d -> cfg.copy(order = d.map { it.id }) } ?: cfg }
    val send = onCfg
    val close = onClose
    val onCfg: (Cfg) -> Unit = { g -> draft = null; send(g) }
    val commit by rememberUpdatedState<() -> Unit>({ if (draft != null) onCfg(cfg) })
    val onClose: () -> Unit = { commit(); close() }
    LaunchedEffect(draft) { if (draft != null) { delay(800); commit() } }
    DisposableEffect(Unit) { onDispose { commit() } }
    fun setDraft(order: List<Int>) { val by = all.associateBy { it.id }; draft = order.mapNotNull { by[it] } }
    // Sections dans la colonne de gauche (comme les réglages) ; on s'ouvre sur "Edit category".
    var page by remember { mutableStateOf("edit") }
    val navFocus = remember { booleanArrayOf(true) }
    var navAt by remember { mutableStateOf("edit") }
    var text by remember { mutableStateOf("") }
    var cur by remember { mutableStateOf(cat) }
    val picked = remember { mutableStateListOf<String>() }
    var catPlacing by remember { mutableStateOf(false) }   // Move : choisir la catégorie sous laquelle placer les cochées
    val cats = remember(all) { all.map { it.cat }.distinct() }
    val visCats = remember(all) { all.filter { !it.hidden }.map { it.cat }.distinct() }
    val catShown = remember(all) { all.groupBy { it.cat }.mapValues { e -> e.value.any { !it.hidden } } }

    val navFoc = remember { NavFoc() }
    // Country : au retour de « Add a country » / « Remove a country », la sélection revient sur la ligne quittée.
    val coMem = remember { PMem { "country" } }
    fun back() {
        when (page) {
            "rename" -> page = "edit"
            "addco", "delco" -> page = "country"
            "move" -> if (catPlacing) catPlacing = false else { navAt = "move"; navFocus[0] = true; page = "edit" }
            else -> if (!navFoc.toNav()) onClose()
        }
    }
    val sec = if (page == "rename") "edit" else if (page == "addco" || page == "delco") "country" else page
    fun setHidden(names: Collection<String>, hide: Boolean) {
        val ns = names.toHashSet()
        onCfg(cfg.copy(ov = setOvMany(cfg.ov, all.filter { it.cat in ns }) { it.copy(hidden = hide) }))
    }
    fun rename(from: String, name: String) {
        val (to, co) = renamedCat(cfg, from, name, all.map { it.cat }.distinct())
        val ov = setOvMany(cfg.ov, all.filter { it.cat == from }) { it.copy(cat = to) }
        val cc = HashMap(cfg.catCountry)
        cc.remove(from)
        if (co != null) cc[to] = co
        onCfg(cfg.copy(ov = ov, cats = cfg.cats.map { if (it == from) to else it }.distinct(), catCountry = cc,
            footOnly = cfg.footOnly.map { if (it == from) to else it }.distinct(),
            lockCats = cfg.lockCats.map { if (it == from) to else it }.distinct(),
            liveOnly = cfg.liveOnly.map { if (it == from) to else it }.distinct()))
    }
    fun setCountry(name: String, code: String) {
        val m = HashMap(cfg.catCountry)
        if (code == "auto") m.remove(name) else m[name] = code
        onCfg(cfg.copy(catCountry = m))
    }
    fun restore(name: String) {
        onCfg(cfg.copy(ov = setOvMany(cfg.ov, all.filter { it.cat == name && cfg.ov[it.id]?.cat?.isNotBlank() == true }) { it.copy(cat = "") }))
    }

    // Colonne de gauche : la catégorie qu'on modifie (pays, nombre de chaînes).
    val inCat = all.filter { it.cat == cur }
    val pside = PSide("Category") { _ ->
        CatSideCard(cur, countryLabel(countryOf(cur, cfg)), inCat.size, inCat.count { it.hidden })
    }
    PanelDialogHost({ back() }) {
        val snav = SNav(
            sec, navFocus,
            listOf("newcat" to "New category", "edit" to "Edit category", "move" to "Move", "country" to "Country", "vis" to "Show / Hide", "del" to "Delete"),
            head = { CatSideCard(cur, countryLabel(countryOf(cur, cfg)) + if (cfg.catCountry.containsKey(cur)) "" else " (auto)", inCat.size, inCat.count { it.hidden }) },
            focusId = navAt, foc = navFoc
        ) { id ->
            navAt = id
            when (id) {
                "newcat" -> { text = ""; page = "newcat" }
                "move" -> { picked.clear(); picked.add(cur); page = "move" }
                else -> page = id
            }
        }
        CompositionLocalProvider(LocalPSide provides pside, LocalEdgeScroll provides false, LocalSNav provides (if (page == "move") null else snav)) {
        when (page) {
            "country" -> CompositionLocalProvider(LocalPMem provides coMem) { PanelShell("Country", { back() }, false) {
                item { PItem("Automatic", "Detected from the name (FR, UK, ES...)", { setCountry(cur, "auto"); onClose() }, autoFocus = true) }
                for (code in allCountryCodes(cfg)) {
                    item { PItem(countryLabel(code), if (isOwnCountry(code)) "Added by you" else "", { setCountry(cur, code); onClose() }) }
                }
                // Pays ajoutés à la main (comme les groupes de TiviMate) : créés ici, gardés avec les réglages des chaînes.
                item { PItem("Add a country\u2026", "Create your own and put this category in it", { text = ""; page = "addco" }) }
                if (cfg.countries.isNotEmpty()) item { PItem("Remove a country\u2026", "Its categories go back to Automatic", { page = "delco" }) }
            } }
            "addco" -> PanelShell("Add a country", { back() }, false,
                actions = {
                    PButton("Save", {
                        val v = text.trim().replace(Regex("\\s+"), " ")
                        if (v.isNotBlank()) {
                            // Même nom qu'un pays existant (intégré ou ajouté) : on prend celui-là.
                            val code = allCountryCodes(cfg).firstOrNull { countryLabel(it).equals(v, true) } ?: "@$v"
                            val m = HashMap(cfg.catCountry); m[cur] = code
                            onCfg(cfg.copy(countries = if (isOwnCountry(code)) (cfg.countries + code).distinct() else cfg.countries, catCountry = m))
                            onClose()
                        }
                    })
                    PButton("Cancel", { back() })
                }
            ) {
                item { PInput("Country name", text, { text = it }, autoFocus = true) }
            }
            "delco" -> PanelShell("Remove a country", { back() }, false) {
                items(cfg.countries.size) { i ->
                    val code = cfg.countries[i]
                    val n = cfg.catCountry.values.count { it == code }
                    PItem(countryLabel(code), if (n == 1) "1 category" else "$n categories", {
                        onCfg(cfg.copy(
                            countries = cfg.countries.filter { it != code },
                            catCountry = cfg.catCountry.filterValues { it != code },
                            country = if (cfg.country == code) "" else cfg.country
                        ))
                        if (cfg.countries.size <= 1) { coMem.last.clear(); coMem.pos.clear() }   // la ligne « Remove a country » disparaît avec le dernier
                        page = "country"
                    }, autoFocus = i == 0)
                }
            }
            "del" -> PanelShell("Delete this category?", { back() }, false) {
                item { PInfo("The category and its channels disappear from your lists. You can bring it back later with Show / Hide.") }
                item {
                    PItem("Yes, delete", "", {
                        val ov = setOvMany(cfg.ov, all.filter { it.cat == cur }) { it.copy(hidden = true) }
                        onCfg(cfg.copy(ov = ov, cats = cfg.cats.filter { it != cur }))
                        onClose()
                    }, autoFocus = true)
                }
            }
            "edit" -> PanelShell("Edit category", { back() }, false) {
                item { PItem("Rename", own(cur), { text = cur.replace("\u200B", ""); page = "rename" }, autoFocus = true) }
                item { PItem("Restore original name", "Undo renaming", { restore(cur); onClose() }) }
                item { PItem("Show all channels", "Make every channel of this category visible", { setHidden(listOf(cur), false) }) }
                // Visible seulement dans Football : ses chaînes servent aux matchs (Watch on…), nulle part ailleurs.
                item { PSwitch("Only in Football", if (cur in cfg.footOnly) "Hidden from Home, Guide, lists and search" else "Show these channels only in the Football hub",
                    cur in cfg.footOnly, { onCfg(cfg.copy(footOnly = if (cur in cfg.footOnly) cfg.footOnly - cur else cfg.footOnly + cur)) }) }
                item {
                    val lk = Lock.on && cur in cfg.lockCats
                    PSwitch("Lock with the code", if (lk) "Closes again when you leave the app" else "", lk, {
                        if (Lock.on) onCfg(cfg.copy(lockCats = if (lk) cfg.lockCats - cur else (cfg.lockCats + cur).distinct()))
                        else Lock.create { onCfg(cfg.copy(lockCats = (cfg.lockCats + cur).distinct())) }
                    })
                }
            }
            "rename" -> PanelShell(
                "Rename category", { page = "edit" }, false,
                actions = {
                    PButton("Save", {
                        val v = text.trim()
                        if (v.isNotBlank() && v != cur.replace("\u200B", "")) { rename(cur, v); onClose() } else page = "edit"
                    })
                    PButton("Cancel", { page = "edit" })
                }
            ) {
                item { PInput("Category name", text, { text = it }, autoFocus = true) }
            }
            "newcat" -> PanelShell(
                "New category", { back() }, false,
                actions = {
                    PButton("Save", {
                        val v = text.trim()
                        if (v.isNotBlank()) {
                            val n = newCatName(cfg, v, all.map { it.cat })
                            onCfg(withCountry(cfg.copy(cats = (cfg.cats + n).distinct()), n))
                        }
                        onClose()
                    })
                    PButton("Cancel", { back() })
                }
            ) {
                item { PInput("Category name", text, { text = it }, autoFocus = true) }
            }
            // Place under… : liste des autres catégories ; OK sur l'une = les cochées passent juste dessous.
            "move" -> if (catPlacing) {
                val rest = visCats.filter { it !in picked }
                val firstTick = visCats.indexOfFirst { it in picked }
                val anchor = if (firstTick > 0) visCats.take(firstTick).lastOrNull { it !in picked } else null
                PanelShell(
                    "Place ${picked.size} categor${if (picked.size == 1) "y" else "ies"} under…", { catPlacing = false }, false,
                    scrollTo = 2 + rest.indexOf(anchor).coerceAtLeast(-1),
                    actions = { PButton("Cancel", { catPlacing = false }) }
                ) {
                    item { PInfo("Go to the category you want them under, then press OK. Back = cancel.") }
                    item { PItem("At the top", "", { onCfg(placeCatsAfter(cfg, all, picked.toSet(), null)); catPlacing = false }, autoFocus = anchor == null) }
                    items(rest, key = { it }) { c ->
                        PItem(own(c), "Place the ${picked.size} ticked here, under this one", { onCfg(placeCatsAfter(cfg, all, picked.toSet(), c)); catPlacing = false }, autoFocus = c == anchor)
                    }
                }
            } else PanelShell(
                "Move categories", { back() }, false,
                scrollTo = 1 + visCats.indexOf(cur).coerceAtLeast(0),
                follow = cfg.order, followIndex = visCats.indexOfFirst { it in picked }.let { if (it >= 0) it + 1 else -1 },
                sideTools = true,
                actions = {
                    PButton("Place under…", { if (picked.isEmpty()) picked.add(cur); catPlacing = true })
                    PButton("Move up", { setDraft(moveCats(cfg, all, picked.toSet(), -1).order) })
                    PButton("Move down", { setDraft(moveCats(cfg, all, picked.toSet(), 1).order) })
                    PButton("To top", { onCfg(moveCatsEdge(cfg, all, picked.toSet(), true)) })
                    PButton("To bottom", { onCfg(moveCatsEdge(cfg, all, picked.toSet(), false)) })
                }
            ) {
                item { PInfo("OK = tick (${picked.size} ticked) · Left = tools") }
                items(visCats, key = { it }) { c ->
                    Box(Modifier.flip(LocalPanelList.current, c, c in picked || (picked.isEmpty() && c == cur))) {
                        PSwitch(
                            own(c), "", c in picked,
                            { if (c in picked) picked.remove(c) else picked.add(c) },
                            autoFocus = c == cur
                        )
                    }
                }
            }
            "vis" -> {
                val allHidden = catShown.values.none { it }
                PanelShell("Category visibility", { back() }, false, actions = { PButton("Done", { onClose() }) }, scrollTo = 1 + cats.indexOf(cur).coerceAtLeast(0)) {
                    item { PSwitch("Hide all", "", allHidden, { setHidden(cats, !allHidden) }) }
                    items(cats, key = { it }) { c ->
                        val shown = catShown[c] == true
                        PSwitch(own(c), "", shown, { setHidden(listOf(c), shown) }, autoFocus = c == cur)
                    }
                }
            }
            else -> page = "edit"
        }
        }
    }
}

// ---------------------------------------------------------------------------
// Réglages : Sources, Guides, Chaînes, Lecteur, Affichage, À propos
// ---------------------------------------------------------------------------
private val SYNC_OPTIONS = listOf(0, 3, 6, 12, 24, 72, 168)

private fun hoursLabel(h: Int): String = when (h) {
    0 -> "Disabled"
    24 -> "1 day"
    72 -> "3 days"
    168 -> "7 days"
    else -> "$h hours"
}

// Dernière section des réglages (Sources, Channels…) : on y revient en rouvrant les réglages. Remise à zéro au redémarrage.
object SetMem { var sec = "" }

@Composable
fun SettingsHub(
    startPage: String, sources: List<Source>, cfg: Cfg, all: List<Channel>, guide: List<GuideCh>,
    report: List<String>, lastSync: Long, recs: List<Rec>, onRecAct: (String, String) -> Unit,
    onSources: (List<Source>) -> Unit, onCfg: (Cfg) -> Unit, onReload: () -> Unit,
    canExit: Boolean, onExit: () -> Unit
) {
    val ctx = LocalContext.current
    // Les réglages s'ouvrent directement en deux colonnes (sur Sources, focus dans la colonne des sections).
    // Rouverts : les réglages reviennent sur la dernière section visitée (tant que l'app tourne).
    var page by remember { mutableStateOf(if (startPage.isEmpty()) SetMem.sec.ifEmpty { "sources" } else startPage) }
    val navFocus = remember { booleanArrayOf(startPage.isEmpty()) }
    val navFoc = remember { NavFoc() }
    var themeKeep by remember { mutableStateOf(-1) }
    var chFoc by remember { mutableStateOf(-1) }
    // Page « Online info » : la sélection revient sur la clé qu'on vient de quitter.
    var onlineFoc by remember { mutableStateOf(0) }
    // Remote control : bouton en cours de réglage, appui long ou non, message de « Add a button ».
    var rcBtn by remember { mutableStateOf("") }
    var rcLong by remember { mutableStateOf(false) }
    var learnMsg by remember { mutableStateOf("") }
    var osApi by remember { mutableStateOf("") }
    var osUser by remember { mutableStateOf("") }
    var osPass by remember { mutableStateOf("") }
    var moving by remember { mutableStateOf("") }   // Menu : élément en cours de déplacement
    var msg by remember { mutableStateOf("") }
    var logoMsg by remember { mutableStateOf("") }
    var logoBusy by remember { mutableStateOf(false) }
    val logoScope = rememberCoroutineScope()
    // Logos : sur toutes les chaînes, ou seulement celles choisies (catégories / chaînes cochées).
    var logoMiss by remember { mutableStateOf(true) }          // true = Auto logos (manquants), false = Replace
    fun autoLogos(onlyMissing: Boolean, subset: List<Channel> = all) {
        if (logoBusy) return
        logoBusy = true
        logoMsg = "Downloading the logo list..."
        val cur = cfg
        logoScope.launch {
            try {
                val p = LogoDb.paths(ctx, false)
                // Les dossiers de logos de l'utilisateur passent avant les logos intégrés.
                val m = LogoDb.match(subset, cur, p, onlyMissing) + LogoPacks.apply(ctx, subset, cur, onlyMissing)
                if (m.isNotEmpty()) onCfg(cur.copy(ov = setLogos(cur.ov, m)))
                val miss = subset.count { it.icon.isBlank() }
                logoMsg = "${m.size} logo(s) set" + (if (subset.size < all.size) " for ${subset.size} chosen channel(s)" else "") + ". " +
                    (if (onlyMissing) "${(miss - m.size).coerceAtLeast(0)} still missing." else "${(subset.size - m.size).coerceAtLeast(0)} not found.")
            } catch (e: Exception) {
                logoMsg = "Failed: ${e.message}"
            }
            logoBusy = false
        }
    }
    // Dossiers de logos (LogoPacks.kt) : ajouter, relire, retirer ; les chaînes sont mises à jour aussitôt.
    var logoLink by remember { mutableStateOf("") }
    var selPack by remember { mutableStateOf("") }
    val cfgLive by rememberUpdatedState(cfg)
    val allLive by rememberUpdatedState(all)
    LaunchedEffect(page) { if (page == "logos") LogoPacks.load(ctx) }
    fun logoWork(start: String, job: suspend () -> LogoPack?) {
        if (logoBusy) return
        logoBusy = true
        logoMsg = start
        logoScope.launch {
            try {
                val p = job()
                val m = LogoPacks.apply(ctx, allLive, cfgLive, false)
                if (m.isNotEmpty()) onCfg(cfgLive.copy(ov = setLogos(cfgLive.ov, m)))
                logoMsg = if (p == null) "" else "${p.n} logo(s) found. ${m.size} channel(s) changed."
                if (p != null && page == "logo_link") { logoLink = ""; page = "logos" }
            } catch (e: Exception) {
                if (e is kotlinx.coroutines.CancellationException) throw e
                logoMsg = if (e is LogoPacks.Bad) e.message.orEmpty() else "The list can't be read right now. Try again in a moment."
            } finally { logoBusy = false }
        }
    }
    val logoFolder = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) {
            LogoPacks.allow(ctx, uri)
            logoWork("Copying the logos…") { LogoPacks.addFolder(ctx, uri.toString()) { n -> logoMsg = "Copying the logos… $n" } }
        }
    }
    var selSrc by remember { mutableStateOf<Source?>(null) }
    var editingId by remember { mutableStateOf<String?>(null) }
    var type by remember { mutableStateOf("xtream") }
    var fName by remember { mutableStateOf("") }
    var fHost by remember { mutableStateOf("") }
    var fUser by remember { mutableStateOf("") }
    var fPass by remember { mutableStateOf("") }
    var fUrl by remember { mutableStateOf("") }
    var fEpg by remember { mutableStateOf("") }
    var fOut by remember { mutableStateOf("m3u8") }
    var fInsecure by remember { mutableStateOf(false) }
    var fUa by remember { mutableStateOf("") }
    var fAuth by remember { mutableStateOf(false) }
    var selCat by remember { mutableStateOf("") }
    var chShowHid by remember { mutableStateOf(false) }
    var editCatName by remember { mutableStateOf<String?>(null) }
    var accTxt by remember { mutableStateOf("") }
    var selEpg by remember { mutableStateOf("") }
    var epgIn by remember { mutableStateOf("") }
    var epgName by remember { mutableStateOf("") }
    var catIn by remember { mutableStateOf("") }
    var cityIn by remember { mutableStateOf("") }
    var editCh by remember { mutableStateOf<Int?>(null) }
    // Réglages > Guides : quel guide fournit chaque chaîne (noté à chaque mise à jour du guide).
    var gSel by remember { mutableStateOf("") }        // ligne à reprendre en revenant sur la page Guides
    var gMenuRet by remember { mutableStateOf("") }    // "chs" : retour sur « Channels » dans le menu du guide
    var gChSel by remember { mutableStateOf(-1) }      // chaîne à reprendre dans la liste des chaînes d'un guide
    var gfIdx by remember { mutableStateOf(0) }
    // Liste des chaînes d'un guide en mode sélection : chaînes cochées (puis « Remove guide from N channels »).
    var gPick by remember { mutableStateOf(false) }
    var gTicked by remember { mutableStateOf(setOf<Int>()) }        // ligne à reprendre dans « Forgotten channels » (voisine après un retrait)
    remember { GuideMap.load(ctx); 0 }
    val byGuide = remember(all, GuideMap.order) { all.groupBy { GuideMap.owner(it.epgId) ?: "" } }
    // Sans guide par choix (« No guide for this channel ») : pas dans la liste des chaînes sans guide.
    val noGuide = remember(byGuide) { byGuide[""].orEmpty().filter { !it.hidden && it.epgId != NO_GUIDE } }
    fun guideLabel(u: String): String {
        val s = sources.firstOrNull { (it.epg.isNotBlank() && it.epg == u) || (it.host.isNotBlank() && u.startsWith(norm(it.host)) && u.contains("xmltv.php")) }
        return if (s != null) "Provider guide · " + own(s.name) else "Provider guide"
    }
    var selRec by remember { mutableStateOf<Rec?>(null) }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            try {
                ctx.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
            } catch (ex: Exception) { }
            fUrl = uri.toString()
        }
    }
    val treePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) {
            try {
                ctx.contentResolver.takePersistableUriPermission(
                    uri, Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
                )
            } catch (ex: Exception) { }
            onCfg(cfg.copy(dvrUri = uri.toString()))
        }
    }
    val exporter = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        if (uri != null) {
            try {
                // Sauvegarde complète : sources, réglages, et tout l'historique gardé sur l'appareil.
                ctx.contentResolver.openOutputStream(uri)?.use { it.write(exportConfig(sources, cfg, exportPrefs(ctx)).toByteArray()) }
                msg = "Backup saved."
            } catch (ex: Exception) {
                msg = "Export failed : ${ex.message}"
            }
        }
    }
    // Sauvegardes automatiques : la liste (null = lecture en cours), celle choisie, et l'interrupteur.
    var bkOn by remember { mutableStateOf(AutoBackup.on(ctx)) }
    var bkList by remember { mutableStateOf<List<BkFile>?>(null) }
    var bkErr by remember { mutableStateOf("") }
    var bkSel by remember { mutableStateOf<BkFile?>(null) }
    var bkBusy by remember { mutableStateOf(false) }
    val bkScope = rememberCoroutineScope()
    val nowSources by rememberUpdatedState(sources)
    LaunchedEffect(page) {
        if (page == "src_bk" && bkList == null) {
            bkErr = ""
            bkList = try { kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { AutoBackup.list(ctx) } }
                catch (e: Exception) { if (e is kotlinx.coroutines.CancellationException) throw e; bkErr = e.message.orEmpty(); emptyList() }
        }
    }
    // Pays qui ont des chaînes visibles, dans l'ordre de l'app (l'ordre choisi s'applique ensuite).
    val coShown = remember(all, cfg.catCountry) { countriesPresent(all.filter { !it.hidden }, cfg.copy(coOrder = emptyList())) }
    // Pays choisi pour la playlist exportée (« » : tous).
    var m3uCo by remember { mutableStateOf("") }
    val m3uExporter = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("audio/x-mpegurl")) { uri ->
        if (uri != null) {
            try {
                val l = Playlist.pick(all, cfg, m3uCo)
                ctx.contentResolver.openOutputStream(uri)?.use { it.write(Playlist.text(l).toByteArray()) }
                msg = "Playlist exported (${l.size} channels)."
                if (page == "m3u_co") page = "channels"
            } catch (ex: Exception) {
                msg = "Export failed : ${ex.message}"
            }
        }
    }
    // « Apply a channel list » : ce que le fichier choisi va changer (null = lecture en cours), puis les réglages d'avant pour « Undo ».
    var clPlan by remember { mutableStateOf<ChanList.Plan?>(null) }
    var clBusy by remember { mutableStateOf(false) }
    var clErr by remember { mutableStateOf("") }
    var clUndo by remember { mutableStateOf<Cfg?>(null) }
    val clPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            clPlan = null; clErr = ""; clUndo = null; page = "applylist"
            bkScope.launch {
                try {
                    val xs = nowSources.filter { it.enabled && it.type == "xtream" }.map { it.id }.toSet()
                    val list = allLive
                    clPlan = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                        val rows = ctx.contentResolver.openInputStream(uri)?.bufferedReader()?.useLines { ChanList.read(it) }.orEmpty()
                        ChanList.plan(rows, list, xs)
                    }
                } catch (e: Exception) {
                    if (e is kotlinx.coroutines.CancellationException) throw e
                    clErr = "This file can't be read."
                }
            }
        }
    }
    fun applyList() {
        val p = clPlan ?: return
        if (clBusy) return
        clBusy = true; clErr = ""
        bkScope.launch {
            try {
                kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { AutoBackup.keepNow(ctx) }
                val was = cfgLive
                val list = allLive
                val next = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) { ChanList.apply(was, list, p) }
                clUndo = was
                onCfg(next)
            } catch (e: Exception) {
                if (e is kotlinx.coroutines.CancellationException) throw e
                clErr = AutoBackup.why(e)
            }
            clBusy = false
        }
    }
    val importer = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            try {
                val t = ctx.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() } ?: ""
                val r = importConfig(t)
                if (r == null) {
                    msg = "Invalid file."
                } else {
                    onSources(r.first)
                    onCfg(r.second.copy(dvrUri = cfg.dvrUri))     // le disque reste celui de cet appareil
                    // Historique, progression, titres cachés, réglages du lecteur… (fichiers de sauvegarde complets).
                    val full = try { org.json.JSONObject(t).optJSONObject("prefs") } catch (e: Exception) { null }
                    if (full != null) importPrefs(ctx, full)
                    msg = if (full != null) "Backup restored. Restart the app to see everything." else "Configuration restored."
                }
            } catch (ex: Exception) {
                msg = "Restore failed : ${ex.message}"
            }
        }
    }

    fun back() {
        msg = ""
        when (page) {
            "", "sources", "guides", "channels", "player", "dvr", "display", "remote", "lock", "about" -> if (!navFoc.toNav()) onExit()
            "rc_pick", "rc_learn" -> page = "remote"
            "pick_tsjump", "sleep" -> page = "player"
            "lock_tv", "lock_mv", "lock_sr" -> page = "lock"
            "pick_alang", "pick_tlang", "pick_tlang2", "pick_buf", "pick_vdec", "pick_adec", "pick_pad", "pick_skip" -> page = "player"
            "logos" -> page = "channels"
            "logo_link", "logo_pack" -> page = "logos"
            "pick_recstart", "pick_recstop", "pick_remlead" -> page = "dvr"
            "sync", "setup" -> page = "sources"
            "theme", "pick_chsel" -> page = "display"
            "src_menu" -> page = "setup"
            "src_backup" -> page = "sources"
            "src_bk" -> page = "src_backup"
            "src_bkok" -> if (!bkBusy) page = "src_bk"
            "src_cats", "src_acc" -> page = "src_menu"
            "src_type" -> if (canExit) page = "setup"
            "src_phone" -> page = "src_type"
            "src_form" -> page = if (editingId != null) "src_menu" else "src_type"
            "guide_menu", "guide_add", "pick_gdays", "guide_none" -> page = "guides"
            // Liste des chaînes d'un guide : retour sur « Channels » (guide ajouté) ou sur le guide du fournisseur.
            // Mode sélection : Retour en sort sans rien changer.
            "guide_chs" -> if (gPick) { gPick = false; gTicked = emptySet() }
                else if (selEpg in cfg.epgs) { gMenuRet = "chs"; page = "guide_menu" } else page = "guides"
            "guide_shift" -> page = "guide_menu"
            "gch_menu", "guide_forgot" -> page = "guide_chs"
            "tmdb_key", "omdb_key", "os_acct" -> page = "online"
            "online" -> page = "display"
            "guide_url" -> page = "guide_menu"
            "guide_ren" -> page = "guide_menu"
            "applylist" -> if (!clBusy) page = "channels"
            "m3u_co" -> page = "channels"
            "co_order" -> if (moving.isNotEmpty()) moving = "" else page = "channels"
            "chlist", "newcat", "delhidden" -> page = "channels"
            "city" -> page = "display"
            "recs", "series" -> page = "dvr"
            "rec_menu" -> page = "recs"
            else -> page = ""
        }
    }
    fun openForm(s: Source?) {
        editingId = s?.id
        if (s != null) type = s.type
        fName = s?.name ?: ""
        fHost = s?.host ?: ""
        fUser = s?.user ?: ""
        fPass = s?.pass ?: ""
        fUrl = s?.url ?: ""
        fEpg = s?.epg ?: ""
        fOut = s?.output ?: "m3u8"
        fInsecure = s?.insecure ?: false
        fUa = s?.userAgent ?: ""
        fAuth = s?.useAuth ?: false
        msg = ""
        page = "src_form"
    }
    var linkBusy by remember { mutableStateOf(false) }
    fun saveForm() {
        val id = editingId ?: "s${System.currentTimeMillis()}"
        val old = sources.firstOrNull { it.id == id }
        val s: Source? = if (type == "m3u") {
            val t = fUrl.trim()
            if (t.isEmpty()) {
                msg = "Enter a link or choose a file."
                null
            } else {
                val src = if (t.startsWith("http") || t.startsWith("content://") || t.startsWith("file://")) t else "http://$t"
                Source(
                    id, fName.trim().ifBlank { "Playlist M3U" }, "m3u",
                    user = if (fAuth) fUser.trim() else "", pass = if (fAuth) fPass.trim() else "",
                    url = src, epg = fEpg.trim(), enabled = old?.enabled ?: true,
                    insecure = fInsecure, userAgent = fUa.trim(), useAuth = fAuth
                )
            }
        } else {
            if (fHost.isBlank()) {
                msg = "Enter the server address."
                null
            } else {
                val host = norm(fHost)
                Source(
                    id, fName.trim().ifBlank { host }, "xtream", host, fUser.trim(), fPass.trim(),
                    epg = fEpg.trim(), enabled = old?.enabled ?: true, insecure = fInsecure,
                    userAgent = fUa.trim(), output = fOut
                )
            }
        }
        // Nouveau lien avec les identifiants : ajouté en Xtream si le fournisseur l'accepte (vérifié d'abord).
        if (s != null && editingId == null && !s.useAuth && s.type == "m3u" && loginInLink(s.url) != null) {
            if (linkBusy) return
            linkBusy = true; msg = "Checking\u2026"
            bkScope.launch {
                val r = smartSource(s)
                linkBusy = false
                if (page != "src_form" || editingId != null) return@launch      // formulaire quitté entre-temps : rien n'est ajouté
                val l = nowSources
                onSources(l + r); msg = ""; page = if (l.isEmpty()) "" else "setup"
            }
            return
        }
        if (s != null) {
            val first = sources.isEmpty()
            onSources(if (editingId != null) sources.map { if (it.id == s.id) s else it } else sources + s)
            msg = ""
            page = if (first) "" else "setup"
        }
    }

    val cats = remember(all, cfg.cats) { (all.map { it.cat } + cfg.cats).distinct() }
    val byCat = remember(all) { all.groupBy { it.cat } }
    val pmem = remember { PMem { page } }

    // Section ouverte (pour la colonne de gauche).
    val sec = when {
        page in listOf("sources", "sync", "setup") || page.startsWith("src_") -> "sources"
        page == "guides" || page.startsWith("guide_") || page == "pick_gdays" -> "guides"
        page in listOf("channels", "logos", "logo_link", "logo_pack", "delhidden", "newcat", "chlist", "applylist", "m3u_co", "co_order") -> "channels"
        page in listOf("player", "pick_alang", "pick_tlang", "pick_tlang2", "pick_buf", "pick_vdec", "pick_adec", "pick_pad", "pick_skip") -> "player"
        page in listOf("dvr", "series", "recs", "rec_menu", "pick_recstart", "pick_recstop", "pick_remlead") -> "dvr"
        page == "about" -> "about"
        page in listOf("remote", "rc_pick", "rc_learn") -> "remote"
        page == "pick_tsjump" || page == "sleep" -> "player"
        page == "lock" || page.startsWith("lock_") -> "lock"
        else -> "display"
    }
    SideEffect { if (page.isNotEmpty()) SetMem.sec = sec }
    // Reverrouillé pendant qu'une liste du contrôle parental était ouverte : retour à sa page, qui redemande le code.
    LaunchedEffect(Lock.tick) { if (Lock.need && page.startsWith("lock_")) page = "lock" }
    val snav = if (page.isEmpty()) null else SNav(sec, navFocus, focusGo = true, foc = navFoc) { page = it }
    // Appui long qui change de page : la ligne choisie disparaît. La sélection attend ici (point invisible, jamais atteint avec
    // les flèches) le temps que la nouvelle page la prenne ; sinon elle partait dans l'écran derrière, qui défilait ou ouvrait son menu.
    val park = remember { FocusRequester() }
    // [0] le point peut recevoir la sélection, [1] il l'a. Il reste ouvert tant qu'il l'a : refermé trop tôt, le système la lui
    // retirait au premier redessin de la page et elle repartait dans l'écran derrière.
    val parkOn = remember { booleanArrayOf(false, false) }
    fun hold() {
        parkOn[0] = true
        try { park.requestFocus() } catch (e: Exception) { }
        if (!parkOn[1]) parkOn[0] = false
    }
    CompositionLocalProvider(LocalPMem provides pmem, LocalEdgeScroll provides true) { SNavFrame(snav) {
    Box(
        Modifier.size(1.dp).focusRequester(park)
            .onFocusChanged {
                if (it.isFocused) parkOn[1] = true
                else if (parkOn[1]) { parkOn[1] = false; parkOn[0] = false }
            }
            .focusProperties { canFocus = parkOn[0] }.focusable()
    )
    when (page) {
        "" -> PanelShell("Settings", { back() }) {
            item { PItem("Sources", "${sources.size} source(s) configured", { page = "sources" }, autoFocus = true) }
            item { PItem("Guides (EPG)", "${cfg.epgs.size} guide(s) added", { page = "guides" }) }
            item { PItem("Channels", "Rename, move, hide, categories", { page = "channels" }) }
            item { PItem("Player", "Preview, audio and subtitles", { page = "player" }) }
            item { PItem("Recording", "Recordings, reminders, storage", { page = "dvr" }) }
            item { PItem("Display", "Theme, channel numbers", { page = "display" }) }
            item { PItem("Remote control", "Buttons in full-screen live TV, timeshift jump", { page = "remote" }) }
            item { PItem("Parental lock", "", { page = "lock" }) }
            item { PItem("About", "", { page = "about" }) }
        }
        // Règle de la 4e ligne (comme Sparkle / les listes de chaînes) : la sélection s'arrête vers la 4e ligne et la liste glisse dessous.
        "remote" -> {
            KeyMap.rev.value
            val btns = KeyMap.allBtns(ctx)
            CompositionLocalProvider(LocalEdgeScroll provides false, LocalGlide provides true) { PanelShell("Remote control", { back() }, actions = { PButton("Done", { back() }) }) {
                item { PInfo("Applies in full-screen live TV, with nothing else open. Back, Home, OK, Up, Down and the number keys keep their role.") }
                btns.forEach { b ->
                    if (b.short) item {
                        val a = KeyMap.get(ctx, b.id, false)
                        PItem(b.label, KeyMap.actLabel(a.ifEmpty { b.defShort }), { rcBtn = b.id; rcLong = false; page = "rc_pick" })
                    }
                    if (b.long) item {
                        val a = KeyMap.get(ctx, b.id, true)
                        PItem("${b.label} (hold down)", KeyMap.actLabel(a.ifEmpty { b.defLong }), { rcBtn = b.id; rcLong = true; page = "rc_pick" })
                    }
                }
                item { PItem("Add a button…", "Press any button on your remote to set it", { learnMsg = ""; page = "rc_learn" }) }
                item { PItem("Reset", "Back to the app's default buttons", { KeyMap.reset(ctx) }) }
            } }
        }
        "rc_pick" -> {
            KeyMap.rev.value
            val b = KeyMap.allBtns(ctx).firstOrNull { it.id == rcBtn }
            if (b == null) { LaunchedEffect(Unit) { page = "remote" } } else {
                val def = if (rcLong) b.defLong else b.defShort
                val cur = KeyMap.get(ctx, b.id, rcLong).ifEmpty { def }
                val opts = ArrayList<Pair<String, String>>()
                if (KeyMap.ACTIONS.none { it.first == def } && def.isNotEmpty()) opts.add(def to KeyMap.actLabel(def))
                opts.addAll(KeyMap.ACTIONS)
                if (b.id.startsWith("k")) opts.add("__remove" to "Remove this button")
                PickList(
                    b.label + (if (rcLong) " (hold down)" else ""), opts, cur,
                    { a ->
                        if (a == "__remove") KeyMap.removeLearned(ctx, b.codes[0]) else KeyMap.set(ctx, b.id, rcLong, a, def)
                        page = "remote"
                    },
                    { page = "remote" },
                    sub = { a -> if (a == def) "Default" else "" }
                )
            }
        }
        "rc_learn" -> PanelShell("Add a button", { page = "remote" }, actions = { PButton("Cancel", { page = "remote" }) }) {
            item {
                // La prochaine touche pressée est apprise (sauf Retour, qui annule, et les touches au rôle fixe).
                Box(Modifier.onPreviewKeyEvent { ev ->
                    val code = ev.nativeKeyEvent.keyCode
                    if (code == android.view.KeyEvent.KEYCODE_BACK || code == android.view.KeyEvent.KEYCODE_ESCAPE) false
                    else {
                        if (ev.type == KeyEventType.KeyDown && ev.nativeKeyEvent.repeatCount == 0) {
                            if (KeyMap.BTNS.any { code in it.codes }) learnMsg = "This button is already in the list."
                            else if (KeyMap.addLearned(ctx, code)) { rcBtn = "k$code"; rcLong = false; page = "rc_pick" }
                            else learnMsg = "This button can't be changed (Back, Home, Up, Down, numbers, volume)."
                        }
                        true
                    }
                }) {
                    PItem("Press a button on your remote", learnMsg.ifEmpty { "Back to cancel" }, { }, autoFocus = true)
                }
            }
        }
        "pick_tsjump" -> PickList(
            "Timeshift jump", KeyMap.TS_JUMPS.map { it to KeyMap.tsLabel(it) }, KeyMap.tsJump(ctx),
            { v -> KeyMap.setTsJump(ctx, v); page = "player" }, { page = "player" },
            sub = { v -> "Hold: " + KeyMap.tsLabel(v * 5) + " per step" }
        )
        "sources" -> PanelShell("Sources", { back() }, actions = { PButton("Done", { back() }) }) {
            item { PValue("My sources", "${sources.size}", { page = "setup" }, autoFocus = true) }
            item { PValue2("Backup and restore", AutoBackup.short(ctx)) { msg = ""; page = "src_backup" } }
            item { PHeader("Updates") }
            item {
                PItem(
                    "Update now",
                    if (SyncState.busy) "Updating…"
                    else "Last: " + (if (lastSync > 0) SimpleDateFormat("dd MMM, HH:mm", Lang.loc).format(Date(lastSync)) else "—"),
                    { if (!SyncState.busy) onReload() },
                    trailing = { f ->
                        if (SyncState.busy) {
                            // High Contrast : ligne choisie blanche -> cercle sombre (il était blanc sur blanc, invisible).
                            androidx.compose.material3.CircularProgressIndicator(
                                Modifier.size(24.dp), color = if (f && Th.solidFocus) Th.focusText else Th.sel, strokeWidth = 3.dp
                            )
                        }
                    }
                )
            }
            item { PValue("Automatic update", if (cfg.syncHours == 0) "Off" else if (cfg.syncHours == 24) "Every day" else "Every " + hoursLabel(cfg.syncHours), { page = "sync" }) }
            item { PSwitch("Update when the app opens", "", cfg.updateOnStart, { onCfg(cfg.copy(updateOnStart = !cfg.updateOnStart)) }) }
            if (msg.isNotBlank()) item { PInfo(msg) }
        }
        "sync" -> PanelShell("Automatic update", { back() }, actions = { PButton("Back", { back() }) }) {
            items(SYNC_OPTIONS, key = { it }) { h ->
                PRadio(
                    hoursLabel(h), "", cfg.syncHours == h,
                    { onCfg(cfg.copy(syncHours = h)); page = "sources" },
                    autoFocus = h == cfg.syncHours
                )
            }
        }
        "setup" -> PanelShell("My sources", { back() }, actions = { PButton("Done", { back() }) }) {
            item {
                PItem(
                    "Add new source", "Playlist (M3U / M3U8) or Xtream Codes",
                    { editingId = null; type = "xtream"; msg = ""; page = "src_type" }, autoFocus = true
                )
            }
            items(sources, key = { it.id }) { s ->
                PItem(
                    own(s.name), (if (s.type == "m3u") "M3U" else "Xtream") + " · Hold OK for options",
                    { onSources(sources.map { if (it.id == s.id) it.copy(enabled = !it.enabled) else it }) },
                    onLong = { hold(); selSrc = s; page = "src_menu" },
                    leading = { f ->
                        val c = if (f && Th.solidFocus) Th.focusText else Th.text
                        Box(
                            Modifier.size(20.dp).softEdge(RoundedCornerShape(3.dp), c, 2.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            if (s.enabled) Text("✓", color = c, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                )
            }
            if (msg.isNotBlank()) item { PInfo(msg) }
        }
        "src_backup" -> PanelShell("Backup and restore", { back() }) {
            item {
                PSwitch("Automatic backup", if (bkOn) AutoBackup.status(ctx, cfg.dvrUri) else "Made when you leave the app", bkOn, { bkOn = !bkOn; AutoBackup.setOn(ctx, bkOn) }, autoFocus = true)
            }
            item { PValue2("Go back to an earlier day", "The last 7 days are kept") { bkList = null; page = "src_bk" } }
            item { PHeader("Copy in another place") }
            item {
                PItem("Save a copy", "Contains your login: keep it private", {
                    try { exporter.launch("elite-tv-backup.json") } catch (ex: Exception) { msg = "No file browser on this TV." }
                })
            }
            item {
                PItem("Restore from a copy", "Choose the file, then restart the app", {
                    try { importer.launch(arrayOf("*/*")) } catch (ex: Exception) { msg = "No file browser on this TV." }
                })
            }
            if (msg.isNotBlank()) item { PInfo(msg) }
        }
        "src_bk" -> PanelShell("Go back to an earlier day", { back() }) {
            val l = bkList
            if (l == null) item { PInfo("Looking for your backups…") }
            else if (l.isEmpty()) item { PItem("No backup yet", bkErr.ifBlank { "The first one is made when you leave the app" }, { back() }, autoFocus = true) }
            else items(l.size) { i ->
                val b = l[i]
                PItem(AutoBackup.label(b.time), if (b.undo) "Before your last restore or channel list" else "", { bkSel = b; bkErr = ""; page = "src_bkok" }, autoFocus = i == 0)
            }
        }
        "src_bkok" -> {
            val b = bkSel
            if (b != null) PanelShell(AutoBackup.label(b.time), { back() }) {
                item { PInfo("Your sources, channels and settings go back to this moment. Your recordings stay. The current state is saved first, so you can undo this. Elite TV restarts by itself.") }
                item {
                    PItem(if (bkBusy) "Restoring…" else "Yes, restore", "", {
                        if (bkBusy) { }
                        else if (Dvr.active()) bkErr = "A recording is in progress. Restore when it has ended."
                        else {
                            bkBusy = true; bkErr = ""
                            bkScope.launch {
                                try {
                                    val go = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { AutoBackup.prepare(ctx, b) }
                                    go()
                                } catch (e: Exception) {
                                    if (e is kotlinx.coroutines.CancellationException) throw e
                                    bkErr = e.message.orEmpty().ifBlank { "This backup can't be restored." }
                                }
                                bkBusy = false
                            }
                        }
                    })
                }
                item { PItem("No, keep everything as it is", "", { back() }, autoFocus = true) }
                if (bkErr.isNotBlank()) item { PInfo(bkErr, true) }
            }
        }
        "src_menu" -> {
            val s = selSrc
            if (s != null) {
                PanelShell(own(s.name), { back() }, actions = { PButton("Back", { back() }) }) {
                    item { PItem("Edit", "", { openForm(s) }, autoFocus = true) }
                    item { PItem("Account status", "Expiry, connections, login check", { accTxt = "Checking..."; page = "src_acc" }) }
                    item { PItem("Choose categories", "Pick the ones you want to keep", { page = "src_cats" }) }
                    item { PItem("Delete this source", "", { onSources(sources.filter { it.id != s.id }); page = "setup" }) }
                }
            }
        }
        "src_acc" -> {
            val s = selSrc
            if (s != null) {
                LaunchedEffect(s.id) { accTxt = fetchAccount(s) }
                PanelShell(s.name + " : account", { back() }, actions = { PButton("Back", { back() }) }) {
                    item { PInfo(accTxt.split("\n").joinToString("\n") { tr(it) }) }
                }
            }
        }
        "src_cats" -> {
            val s = selSrc
            if (s != null) {
                val mine = remember(all, s) { all.filter { it.src == s.id || it.src == s.name } }
                val scats = remember(mine) { mine.map { it.cat }.distinct() }
                val mineBy = remember(mine) { mine.groupBy { it.cat } }
                fun setHid(names: Collection<String>, hide: Boolean) {
                    val ns = names.toHashSet()
                    onCfg(cfg.copy(ov = setOvMany(cfg.ov, mine.filter { it.cat in ns }) { it.copy(hidden = hide) }))
                }
                val keptCount = scats.count { c -> mineBy[c]?.any { !it.hidden } == true }
                PanelShell(
                    s.name + " : categories", { back() },
                    scrollTo = 0,
                    actions = {
                        PButton("Select all", { setHid(scats, false) })
                        PButton("Unselect all", { setHid(scats, true) })
                        PButton("Done", { back() })
                    }
                ) {
                    item { PInfo("$keptCount of ${scats.size} categories selected. OK = select / unselect.") }
                    items(scats, key = { it }) { c ->
                        val n = mineBy[c]?.size ?: 0
                        val on = mineBy[c]?.any { !it.hidden } == true
                        PSwitch(own(c), "$n channel(s)", on, { setHid(listOf(c), on) }, autoFocus = c == scats.first())
                    }
                }
            }
        }
        "src_type" -> PanelShell(
            "Add new source", { back() },
            actions = {
                PButton("Next", { openForm(null) }, autoFocus = false)
                if (canExit) PButton("Back", { back() })
            }
        ) {
            item { PRadio("Playlist (m3u)", "M3U / M3U8 link or local file", type == "m3u", { type = "m3u" }, autoFocus = true) }
            item { PRadio("Xtream Codes", "Server, username and password", type == "xtream", { type = "xtream" }) }
            item { PItem("With a phone", "Scan a QR code and type the login on the phone", { msg = ""; page = "src_phone" }) }
            item {
                PItem(
                    "Restore configuration", "Use a file exported from another device (iptv-config.json)",
                    { try { importer.launch(arrayOf("*/*")) } catch (ex: Exception) { msg = "No file browser on this TV." } }
                )
            }
            if (msg.isNotBlank()) item { PInfo(msg) }
        }
        "src_phone" -> PanelShell("With a phone", { back() }) {
            item {
                Box(Modifier.padding(horizontal = 12.dp, vertical = 10.dp)) {
                    PhoneBox(130) { l ->
                        val first = sources.isEmpty()
                        onSources(sources + phoneSource(l))
                        page = if (first) "" else "setup"
                    }
                }
            }
            item { PItem("Type with the remote", "", { openForm(null) }, autoFocus = true) }
        }
        "src_form" -> PanelShell(
            if (type == "m3u") "Playlist (m3u)" else "Xtream Codes", { back() },
            actions = {
                PButton(if (editingId != null) "Save" else "Next", { saveForm() })
                PButton("Back", { back() })
            }
        ) {
            if (type == "m3u") {
                item { PInput("Playlist address (URL)", fUrl, { fUrl = it }, autoFocus = true) }
                item {
                    PItem(
                        "Select local playlist", "Pick an M3U / M3U8 file on this device",
                        {
                            try { picker.launch(arrayOf("*/*")) } catch (ex: Exception) { msg = "No file browser on this TV: use a link (URL)." }
                        }
                    )
                }
                item { PSwitch("Use authentication", "Username and password for the playlist link", fAuth, { fAuth = !fAuth }) }
                if (fAuth) {
                    item { PInput("Username", fUser, { fUser = it }) }
                    item { PInput("Password", fPass, { fPass = it }) }
                }
            } else {
                item { PInput("Server (http://host:port)", fHost, { fHost = it }, autoFocus = true) }
                item { PInput("Username", fUser, { fUser = it }) }
                item { PInput("Password", fPass, { fPass = it }) }
            }
            item { PSwitch("Allow insecure connection", "Accept invalid or self-signed certificates", fInsecure, { fInsecure = !fInsecure }) }
            if (type != "m3u") {
                item {
                    PItem(
                        "Output", if (fOut == "ts") "MPEGTS" else "HLS (m3u8)",
                        { fOut = if (fOut == "ts") "m3u8" else "ts" }
                    )
                }
            }
            item { PInput("User Agent (optional)", fUa, { fUa = it }) }
            item { PInput("Name (optional)", fName, { fName = it }) }
            item { PInput("XMLTV guide for this source (optional)", fEpg, { fEpg = it }) }
            if (msg.isNotBlank()) item { PInfo(msg, true) }
        }
        "guides" -> CompositionLocalProvider(LocalEdgeScroll provides false, LocalGlide provides true) { PanelShell("Guides (EPG)", { back() }, actions = { PButton("Done", { back() }) }) {
            val noMap = GuideMap.order.isEmpty()
            fun chCount(u: String): String = if (noMap) "" else (byGuide[u]?.size ?: 0).let { if (it == 1) "1 channel" else "$it channels" }
            // Réglages en haut, puis les guides (« Add a guide » en tête de leur liste).
            item { PHeader("Options") }
            // Retour de « Days ahead » : la sélection revient sur cette ligne.
            item { PValue("Days ahead", GuideDays.label(GuideDays.hours), { gSel = "#days"; page = "pick_gdays" }, autoFocus = gSel.isEmpty() || gSel == "#days") }
            item { PSwitch("Only use my guides", "Ignores your provider's guide", cfg.ownEpgOnly, { onCfg(cfg.copy(ownEpgOnly = !cfg.ownEpgOnly)) }) }
            item { PInfo("Changes apply at the next guide update.") }
            item { PSwitch("Translate descriptions", when (Translate.state) {
                "load" -> "Downloading German…"
                "ready" -> "German to English, translated by Google"
                "fail" -> "Download failed. Turn it off and on again."
                else -> "German to English, in the vertical list"
            }, Translate.on, { Translate.set(ctx, !Translate.on) }) }
            item { PHeader("Your guides") }
            item { PItem("Add a guide", "", { gSel = "#add"; epgIn = ""; epgName = ""; page = "guide_add" }, autoFocus = gSel == "#add") }
            items(cfg.epgs.size) { i ->
                val u = cfg.epgs[i]
                val nm = cfg.epgNames[u].orEmpty()
                PItem(if (nm.isBlank()) "Source ${i + 1}" else own(nm), chCount(u), { selEpg = u; epgName = nm; gSel = u; gMenuRet = ""; page = "guide_menu" }, autoFocus = gSel == u)
            }
            // Guides du fournisseur (Xtream) : ce qu'ils fournissent, en lecture seule.
            val prov = GuideMap.order.filter { it !in cfg.epgs }
            items(prov.size) { i ->
                val u = prov[i]
                PItem(guideLabel(u), chCount(u), { selEpg = u; gSel = u; page = "guide_chs" }, autoFocus = gSel == u)
            }
            if (noMap) item { PInfo("Channel lists per guide appear after the next guide update.") }
            else item { PItem("Channels without a guide", if (noGuide.isEmpty()) "Every visible channel has programmes" else "${noGuide.size} visible channel(s) with no programmes",
                { gSel = "#none"; page = "guide_none" }, autoFocus = gSel == "#none") }
            if (msg.isNotBlank()) item { PInfo(msg) }
        } }
        "pick_gdays" -> PanelShell("Days ahead", { back() }, actions = { PButton("Back", { back() }) }) {
            item { PInfo("How far ahead the guide keeps programmes (up to what your guide provides). Applies at the next guide update.") }
            items(GuideDays.CHOICES.size) { i ->
                val h = GuideDays.CHOICES[i]
                PRadio(GuideDays.label(h), "", GuideDays.hours == h, { GuideDays.set(ctx, h); page = "guides" }, autoFocus = GuideDays.hours == h)
            }
        }
        "tmdb_key" -> PanelShell("TMDB key", { page = "online" }, actions = {
            PButton("Save", { Tmdb.setKey(ctx, epgIn); page = "online" })
            PButton("Clear", { Tmdb.setKey(ctx, ""); page = "online" })
            PButton("Cancel", { page = "online" })
        }) {
            item { PInfo("On themoviedb.org: create a free account, then Settings > API, and copy the \"API Key\". Used to find better programme pictures.") }
            item { PInput("TMDB API key", epgIn, { epgIn = it }, autoFocus = true) }
        }
        "online" -> PanelShell("Online services", { page = "display" }, actions = { PButton("Back", { page = "display" }) }) {
            item {
                PItem("TMDB key", (if (Tmdb.key(ctx).isBlank()) "Not set (free key from themoviedb.org) · " else "Set, OK to change · ") + "Pictures, details, trailers, age ratings",
                    { onlineFoc = 0; epgIn = Tmdb.key(ctx); page = "tmdb_key" }, autoFocus = onlineFoc == 0)
            }
            item {
                PItem("OMDb key", (if (Scores.omdbKey(ctx).isBlank()) "Not set (free key from omdbapi.com) · " else "Set, OK to change · ") + "IMDb and Rotten Tomatoes scores",
                    { onlineFoc = 1; epgIn = Scores.omdbKey(ctx); page = "omdb_key" }, autoFocus = onlineFoc == 1)
            }
            item {
                PItem("OpenSubtitles", (if (!OpenSubs.ready(ctx)) "Not set (free account on opensubtitles.com) · " else "Set, OK to change · ") + "Subtitles for films and series",
                    { onlineFoc = 2; osApi = OpenSubs.apiKey(ctx); osUser = OpenSubs.user(ctx); osPass = OpenSubs.pass(ctx); page = "os_acct" }, autoFocus = onlineFoc == 2)
            }
        }
        "os_acct" -> PanelShell("OpenSubtitles", { page = "online" }, actions = {
            PButton("Save", { OpenSubs.setAccount(ctx, osApi, osUser, osPass); page = "online" })
            PButton("Clear", { OpenSubs.setAccount(ctx, "", "", ""); page = "online" })
            PButton("Cancel", { page = "online" })
        }) {
            item { PInfo("On opensubtitles.com: create a free account, then open \"API consumers\" and create a key. A free account allows about 20 downloads a day; subtitles already downloaded don't count again.") }
            item { PInput("API key", osApi, { osApi = it }, autoFocus = true) }
            item { PInput("Username", osUser, { osUser = it }) }
            item { PInput("Password", osPass, { osPass = it }, password = true) }
        }
        "omdb_key" -> PanelShell("OMDb key", { page = "online" }, actions = {
            PButton("Save", { Scores.setOmdbKey(ctx, epgIn); page = "online" })
            PButton("Clear", { Scores.setOmdbKey(ctx, ""); page = "online" })
            PButton("Cancel", { page = "online" })
        }) {
            item { PInfo("On omdbapi.com: request a free key (1,000 lookups a day). Shows IMDb and Rotten Tomatoes scores on films and series instead of the provider's score.") }
            item { PInput("OMDb API key", epgIn, { epgIn = it }, autoFocus = true) }
        }
        "guide_menu" -> PanelShell("Guide", { back() }, actions = { PButton("Back", { back() }) }) {
            item { PItem("Rename", cfg.epgNames[selEpg].orEmpty().let { if (it.isBlank()) "No name" else own(it) }, { epgName = cfg.epgNames[selEpg].orEmpty(); page = "guide_ren" }, autoFocus = gMenuRet != "chs") }
            if (GuideMap.order.isNotEmpty()) item {
                val n = byGuide[selEpg]?.size ?: 0
                PItem("Channels", if (n == 0) "No channel of yours uses this guide" else "$n channel(s) get their programmes from it", { page = "guide_chs" }, autoFocus = gMenuRet == "chs")
            }
            item { PItem("Address", own(selEpg), { epgIn = selEpg; page = "guide_url" }) }
            item {
                PItem("Move to top (priority)", "", { onCfg(cfg.copy(epgs = listOf(selEpg) + cfg.epgs.filter { it != selEpg })); page = "guides" })
            }
            item { PItem("Shift time", shiftLabel(cfg.guideShift[selEpg] ?: 0) + " · all channels of this guide", { page = "guide_shift" }) }
            item {
                PItem("Delete this guide", "", { onCfg(cfg.copy(epgs = cfg.epgs.filter { it != selEpg }, epgNames = cfg.epgNames - selEpg, guideShift = cfg.guideShift - selEpg)); page = "guides" })
            }
        }
        // Chaînes de l'utilisateur qui prennent leurs programmes dans ce guide (dans l'ordre de ses listes).
        "guide_chs" -> {
            val l = byGuide[selEpg].orEmpty()
            val ttl = cfg.epgNames[selEpg].orEmpty().let { if (it.isNotBlank()) own(it) else if (selEpg in cfg.epgs) "Source ${cfg.epgs.indexOf(selEpg) + 1}" else guideLabel(selEpg) }
            // La liste s'ouvre sur la chaîne à reprendre (sinon elle peut être hors de l'écran et la sélection ne s'y pose pas).
            val ix0 = l.indexOfFirst { it.id == gChSel }
            val head = (if (cfg.epgForget[selEpg].orEmpty().isNotEmpty() && !gPick) 1 else 0) + (if (l.isNotEmpty()) 1 else 0) + (if (gPick && gTicked.isNotEmpty()) 1 else 0)
            PanelShell(ttl, { back() }, actions = { PButton("Back", { back() }) }, scrollTo = if (ix0 >= 0) head + ix0 else 0) {
                // Chaînes que ce guide doit ignorer : la liste pour les remettre.
                val fg = cfg.epgForget[selEpg].orEmpty()
                if (fg.isNotEmpty() && !gPick) item { PItem("Forgotten channels", if (fg.size == 1) "1 channel ignored by this guide" else "${fg.size} channels ignored by this guide",
                    { gChSel = -2; gfIdx = 0; page = "guide_forgot" }, autoFocus = gChSel == -2) }
                // Sélection de plusieurs chaînes : on coche avec OK, puis une seule action pour toutes.
                if (l.isNotEmpty()) {
                    if (!gPick) item { PItem("Select channels", "Tick several channels, then remove their guide in one go", { gPick = true; gTicked = emptySet() }) }
                    else if (gTicked.isEmpty()) item { PItem("Cancel selection", "OK on a channel ticks it", { gPick = false }) }
                    else {
                        item { PItem("Remove guide from ${gTicked.size} " + (if (gTicked.size == 1) "channel" else "channels"),
                            "Only the ticked channels \u00b7 others using the same IDs keep it", {
                                // Sélection ensuite sur la chaîne au-dessus de la première retirée.
                                val first = l.indexOfFirst { it.id in gTicked }
                                val keep = l.filter { it.id !in gTicked }
                                gChSel = (l.take(first.coerceAtLeast(0)).lastOrNull { it.id !in gTicked } ?: keep.firstOrNull())?.id ?: -1
                                onCfg(cfg.copy(ov = cfg.ov + gTicked.associateWith { id -> (cfg.ov[id] ?: Ov()).copy(epg = NO_GUIDE) }))
                                gPick = false; gTicked = emptySet()
                            }) }
                        item { PItem("Cancel selection", "Untick everything", { gPick = false; gTicked = emptySet() }) }
                    }
                }
                if (l.isEmpty()) item { PInfo("None of your channels gets its programmes from this guide. Another guide higher in the list may already cover them.") }
                // OK : petit menu (modifier la chaîne, ou la faire oublier par ce guide). Retour : sur la même chaîne.
                val selIn = l.any { it.id == gChSel }
                items(l.size) { i ->
                    val c = l[i]
                    val tk = c.id in gTicked
                    PItem(own(niceName(c.name)), listOfNotNull(if (c.hidden) "Hidden" else null, c.cat.ifBlank { null }?.let { own(it) }, own(c.epgId),
                        if (c.epgId in fg) "Forgotten \u00b7 at the next guide update" else null).joinToString(" · "),
                        // Mode sélection : OK coche / décoche (la sélection ne bouge pas) ; sinon le petit menu de la chaîne.
                        { gChSel = c.id; if (gPick) gTicked = if (tk) gTicked - c.id else gTicked + c.id else page = "gch_menu" },
                        icon = c.icon, autoFocus = if (selIn) c.id == gChSel else (i == 0 && gChSel != -2),
                        trailing = if (!gPick) null else { f ->
                            val col = if (f && Th.solidFocus) Th.focusText else Th.text
                            Box(Modifier.size(22.dp).clip(RoundedCornerShape(5.dp)).softEdge(RoundedCornerShape(5.dp), col, 2.dp)
                                .background(if (tk) col else Color.Transparent), contentAlignment = Alignment.Center) {
                                if (tk) Text("\u2713", color = if (f && Th.solidFocus) Th.focusBg else Th.bgBottom, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                            }
                        })
                }
            }
        }
        // Menu d'une chaîne dans la liste d'un guide.
        "gch_menu" -> {
            val c = byGuide[selEpg].orEmpty().firstOrNull { it.id == gChSel }
            PanelShell(c?.let { own(niceName(it.name)) } ?: "Channel", { back() }, actions = { PButton("Back", { back() }) }) {
                if (c == null) item { PInfo("This channel is no longer in this guide's list.") }
                else {
                    val fg = cfg.epgForget[selEpg].orEmpty()
                    val gone = c.epgId in fg
                    item { PItem("Edit channel", "Name, logo, EPG ID…", { editCh = c.id }, autoFocus = true) }
                    // Cette chaîne seulement (ex. Sky Comedy d'Allemagne qui a pris le guide anglais) : les autres chaînes
                    // avec le même ID gardent leurs programmes.
                    item { PItem("Remove guide from this channel", "Only this channel \u00b7 others using this ID keep it", {
                        // La chaîne quitte la liste : la sélection va sur sa voisine.
                        val gl = byGuide[selEpg].orEmpty(); val gi = gl.indexOfFirst { it.id == c.id }
                        gChSel = (gl.getOrNull(gi - 1) ?: gl.getOrNull(gi + 1))?.id ?: -1   // celle du dessus d'abord
                        onCfg(cfg.copy(ov = cfg.ov + (c.id to (cfg.ov[c.id] ?: Ov()).copy(epg = NO_GUIDE))))
                        page = "guide_chs"
                    }) }
                    item { PItem(if (gone) "Remember in this guide" else "Forget in this guide",
                        if (gone) "This guide will supply ${c.epgId} again at the next guide update"
                        else "This guide ignores ${c.epgId} for every channel using it, from the next guide update",
                        {
                            val nl = if (gone) fg - c.epgId else (fg + c.epgId).distinct()
                            onCfg(cfg.copy(epgForget = if (nl.isEmpty()) cfg.epgForget - selEpg else cfg.epgForget + (selEpg to nl)))
                            page = "guide_chs"
                        }) }
                }
            }
        }
        // Chaînes oubliées par un guide : OK la remet (au prochain chargement du guide).
        "guide_forgot" -> PanelShell("Forgotten channels", { back() }, actions = { PButton("Back", { back() }) }) {
            val fg = cfg.epgForget[selEpg].orEmpty()
            if (fg.isEmpty()) item { PInfo("This guide ignores no channel.") }
            else item { PInfo("OK puts a channel back in this guide at the next guide update.") }
            items(fg.size) { i ->
                val id = fg[i]
                val names = all.filter { it.epgId == id }.map { niceName(it.name) }.distinct()
                PItem(own(names.firstOrNull() ?: id), own((if (names.size > 1) names.drop(1).joinToString(", ") + " \u00b7 " else "") + id), {
                    val nl = fg - id
                    onCfg(cfg.copy(epgForget = if (nl.isEmpty()) cfg.epgForget - selEpg else cfg.epgForget + (selEpg to nl)))
                    // Retirée : la sélection va sur la voisine (ou retour à la liste s'il n'en reste plus).
                    if (nl.isEmpty()) { gChSel = -1; page = "guide_chs" } else gfIdx = i.coerceAtMost(nl.size - 1)
                }, autoFocus = i == gfIdx.coerceIn(0, fg.size - 1))
            }
        }
        // Chaînes visibles sans programmes : à corriger avec « Change EPG ID » (OK ouvre l'éditeur de la chaîne).
        "guide_none" -> PanelShell("Channels without a guide", { back() }, actions = { PButton("Back", { back() }) }) {
            if (noGuide.isEmpty()) item { PInfo("Every visible channel gets programmes from a guide.") }
            else item { PInfo("OK on a channel opens its editor: use Change EPG ID to link it to a guide.") }
            items(noGuide.size) { i ->
                val c = noGuide[i]
                PItem(own(niceName(c.name)), listOfNotNull(c.cat.ifBlank { null }?.let { own(it) }, if (c.epgId.isBlank()) "No EPG ID" else "EPG ID not found: " + c.epgId).joinToString(" · "),
                    { editCh = c.id }, icon = c.icon, autoFocus = i == 0)
            }
        }
        "guide_shift" -> PickList(
            "Shift time of this guide", SHIFT_OPTIONS.map { it to shiftLabel(it) }, cfg.guideShift[selEpg] ?: 0,
            { m -> onCfg(cfg.copy(guideShift = if (m == 0) cfg.guideShift - selEpg else cfg.guideShift + (selEpg to m))); page = "guide_menu" },
            { page = "guide_menu" }, sub = { m -> if (m == 0) "The guide is downloaded again after a change" else "" }
        )
        "guide_url" -> PanelShell(
            "Guide address", { page = "guide_menu" },
            actions = {
                PButton("Save", {
                    val nu = norm(epgIn.trim())
                    if (epgIn.isNotBlank() && nu != selEpg && nu !in cfg.epgs) {
                        val old = selEpg
                        // Le nom et le décalage horaire suivent la nouvelle adresse.
                        onCfg(cfg.copy(
                            epgs = cfg.epgs.map { if (it == old) nu else it },
                            epgNames = cfg.epgNames[old]?.let { (cfg.epgNames - old) + (nu to it) } ?: cfg.epgNames,
                            guideShift = cfg.guideShift[old]?.let { (cfg.guideShift - old) + (nu to it) } ?: cfg.guideShift
                        ))
                        selEpg = nu
                    }
                    page = "guide_menu"
                })
                PButton("Back", { page = "guide_menu" })
            }
        ) {
            item { PInput("URL of an .xml or .gz file", epgIn, { epgIn = it }, autoFocus = true) }
        }
        "guide_ren" -> PanelShell(
            "Rename guide", { page = "guide_menu" },
            actions = {
                PButton("Save", {
                    val n = epgName.trim()
                    onCfg(cfg.copy(epgNames = if (n.isBlank()) cfg.epgNames - selEpg else cfg.epgNames + (selEpg to n)))
                    page = "guides"
                })
                PButton("Back", { page = "guide_menu" })
            }
        ) {
            item { PInput("Guide name", epgName, { epgName = it }, autoFocus = true) }
        }
        "guide_add" -> PanelShell(
            "Add a guide", { back() },
            actions = {
                PButton("Save", {
                    if (epgIn.isNotBlank()) {
                        val u = norm(epgIn)
                        val n = epgName.trim()
                        onCfg(cfg.copy(epgs = (cfg.epgs + u).distinct(), epgNames = if (n.isBlank()) cfg.epgNames else cfg.epgNames + (u to n)))
                    }
                    page = "guides"
                })
                PButton("Back", { back() })
            }
        ) {
            item { PInput("Name (optional)", epgName, { epgName = it }, autoFocus = true) }
            item { PInput("Guide link (XMLTV, .xml or .gz)", epgIn, { epgIn = it }) }
        }
        "channels" -> PanelShell("Channels", { back() }, actions = { PButton("Done", { back() }) }) {
            item { PSwitch("Channel numbers", "", cfg.showNums, { onCfg(cfg.copy(showNums = !cfg.showNums)) }, autoFocus = true) }
            item { PValue2("Logos", logoMsg.ifBlank { "Fill or replace the missing ones" }) { page = "logos" } }
            if (coShown.count { it != "OTHER" } > 1) item {
                PItem("Order of countries", own(coSorted(coShown, cfg.coOrder).filter { it != "OTHER" }.take(4).joinToString(", ") { countryLabel(it) }), { moving = ""; page = "co_order" })
            }
            item { PSwitch("Mix all sources together", "Same categories shown as one", cfg.merge, { onCfg(cfg.copy(merge = !cfg.merge)) }) }
            item { PHeader("Clean up") }
            item {
                val nh = all.count { it.hidden }
                PItem("Remove hidden channels", if (nh == 0) "No hidden channel" else "$nh hidden · you can bring them back", { if (nh > 0) page = "delhidden" })
            }
            if (cfg.deleted.isNotEmpty()) item { PItem("Bring back removed channels", "${cfg.deleted.size} removed", { onCfg(cfg.copy(deleted = emptyList())); msg = "The removed channels are back." }) }
            item { PHeader("Playlist file") }
            item { PItem("Export as a playlist", "Your visible channels, in an M3U file", { msg = ""; page = "m3u_co" }) }
            item {
                PItem("Apply a channel list", "Guide IDs, logos and groups from an M3U file", {
                    try { clPicker.launch(arrayOf("*/*")) } catch (ex: Exception) { msg = "No file browser on this TV." }
                })
            }
            if (msg.isNotBlank()) item { PInfo(msg) }
        }
        // Ordre des pays : même geste que le menu de gauche (OK pour prendre, Haut / Bas, OK pour poser).
        "co_order" -> {
            val cos = coSorted(coShown, cfg.coOrder)
            val mine = cos.filter { it != "OTHER" }
            CompositionLocalProvider(LocalEdgeScroll provides false) { PanelShell(
                "Order of countries", { back() },
                actions = { PButton("Done", { moving = ""; page = "channels" }) },
                follow = mine, followIndex = if (moving.isEmpty()) -1 else mine.indexOf(moving) + 2
            ) {
                item { PInfo("OK to pick a country, Up / Down to move it, then OK to drop it.") }
                item { PItem("All countries", "Always first", { }) }
                itemsIndexed(mine, key = { _, k -> k }) { i, k ->
                    val mv = moving == k
                    // armed : le relâchement du OK qui a pris le pays ne doit pas le reposer.
                    val armed = remember(k) { booleanArrayOf(false) }
                    val mpl = LocalPanelList.current
                    Box(Modifier.flip(mpl, k, mv).onPreviewKeyEvent {
                        if (!mv) { armed[0] = false; false }
                        else when (it.key) {
                            Key.DirectionUp, Key.DirectionDown -> {
                                if (it.type == KeyEventType.KeyDown && (it.nativeKeyEvent.repeatCount == 0 || mpl?.settled != false))
                                    onCfg(cfg.copy(coOrder = coMove(cos, cfg.coOrder, k, if (it.key == Key.DirectionUp) -1 else 1)))
                                true
                            }
                            Key.DirectionCenter, Key.Enter, Key.NumPadEnter -> {
                                if (it.type == KeyEventType.KeyDown && it.nativeKeyEvent.repeatCount == 0) armed[0] = true
                                else if (it.type == KeyEventType.KeyUp && armed[0]) { armed[0] = false; moving = "" }
                                true
                            }
                            else -> false
                        }
                    }) {
                        PItem(own((if (mv) "\u2195  " else "${i + 1}.  ") + countryLabel(k)), if (mv) "Moving: Up / Down, then OK" else "", { moving = k }, autoFocus = i == 0, onLong = { moving = k })
                    }
                }
                if ("OTHER" in cos) item { PItem(own(countryLabel("OTHER")), "Always last", { }) }
                item { PItem("Reset order", "Back to the order of the app", { moving = ""; onCfg(cfg.copy(coOrder = emptyList())) }) }
            } }
        }
        // Un fichier par pays, ou tous ; seulement les pays qui ont des chaînes visibles.
        "m3u_co" -> PanelShell("Export as a playlist", { back() }) {
            val n = Playlist.counts(all, cfg)
            fun save(co: String) {
                m3uCo = co
                try { m3uExporter.launch(Playlist.file(if (co.isEmpty()) "" else countryLabel(co))) } catch (ex: Exception) { msg = "No file browser on this TV." }
            }
            item { PInfo("The file contains your login. Keep it for your own devices.") }
            item { PItem("All countries", "${n.sumOf { it.second }} channel(s)", { save("") }, autoFocus = true) }
            for ((co, k) in n) item { PItem(own(countryLabel(co)), "$k channel(s)", { save(co) }) }
            if (msg.isNotBlank()) item { PInfo(msg) }
        }
        "applylist" -> PanelShell("Apply a channel list", { back() }) {
            val p = clPlan
            if (clErr.isNotBlank()) item { PInfo(clErr, true) }
            if (p == null) { if (clErr.isBlank()) item { PInfo("Reading the list…") } }
            else if (p.hits.isEmpty()) item { PInfo("No channel of this file is in your playlist.") }
            else {
                item { PInfo("${p.hits.size} channels found in your playlist.") }
                if (p.missing > 0) item { PInfo("${p.missing} are no longer in your playlist.") }
                if (p.other > 0) item { PInfo("${p.other} skipped: their name is not the same.") }
                val u = clUndo
                // La même ligne devient « Undo » : la sélection reste dessus.
                item {
                    PItem(
                        if (u == null) "Apply" else "Undo",
                        if (u != null) "Done. OK puts everything back as before." else if (clBusy) "Saving your settings first…" else "Guide ID, logo, group and order. Links stay your provider's.",
                        { if (u == null) applyList() else { onCfg(u); clUndo = null } }, autoFocus = true
                    )
                }
            }
        }
        "logos" -> PanelShell("Logos", { page = "channels" }, actions = { PButton("Back", { page = "channels" }) }) {
            item { PItem("Auto logos", "Fill missing logos from GitHub (tv-logos), by country", { logoMiss = true; autoLogos(true) }, autoFocus = logoMiss) }
            item { PItem("Replace logos", "Use tv-logos even where the playlist has a logo (your own logos are kept)", { logoMiss = false; autoLogos(false) }, autoFocus = !logoMiss) }
            item {
                PItem(
                    "Logo priority",
                    if (cfg.logoPrio == "xmltv") "1) XMLTV guide   2) playlist" else "1) playlist   2) XMLTV guide",
                    { onCfg(cfg.copy(logoPrio = if (cfg.logoPrio == "xmltv") "playlist" else "xmltv")) }
                )
            }
            item { PHeader("Your own logos") }
            item { PItem("Add a link", "A folder of logos on GitHub", { if (!logoBusy) logoMsg = ""; page = "logo_link" }) }
            item {
                PItem("Add a folder", "Logos from a drive, copied into the app", {
                    if (!logoBusy) try { logoFolder.launch(null) } catch (ex: Exception) { logoMsg = "No folder picker on this TV." }
                })
            }
            items(LogoPacks.list, key = { "lp_" + it.id }) { p ->
                PValue2(own(p.name), if (!LogoPacks.here(ctx, p)) "Not on this TV: add the folder again" else if (p.dir) "${p.n} logo(s) · folder" else "${p.n} logo(s) · GitHub") { selPack = p.id; page = "logo_pack" }
            }
            if (logoMsg.isNotBlank()) item { PInfo(logoMsg) }
        }
        "logo_link" -> PanelShell(
            "Add a link", { back() },
            actions = {
                PButton("Save", { if (logoLink.isNotBlank()) { val l = logoLink; logoWork("Reading the list…") { LogoPacks.addLink(ctx, l) } } })
                PButton("Back", { back() })
            }
        ) {
            item { PInput("GitHub link", logoLink, { logoLink = it }, autoFocus = true) }
            item { PInfo("A whole repository, or one folder. Logos are matched by channel name: bbc one.png, bbc-one.svg") }
            if (logoMsg.isNotBlank()) item { PInfo(logoMsg) }
        }
        "logo_pack" -> {
            val p = LogoPacks.list.firstOrNull { it.id == selPack }
            if (p == null) LaunchedEffect(Unit) { page = "logos" }
            else PanelShell(own(p.name), { back() }, actions = { PButton("Back", { back() }) }) {
                item {
                    PItem("Update", if (p.dir) "Copy the folder again" else "Read the list again", {
                        logoWork(if (p.dir) "Copying the logos…" else "Reading the list…") { LogoPacks.again(ctx, p) { n -> logoMsg = "Copying the logos… $n" } }
                    }, autoFocus = true)
                }
                if (LogoPacks.list.size > 1 && LogoPacks.list.first().id != p.id) item {
                    PItem("Move to top (priority)", "", { if (!logoBusy) { LogoPacks.top(ctx, p); page = "logos"; logoWork("") { null } } })
                }
                item {
                    PItem("Remove these logos", "Channels get their previous logo back", {
                        if (!logoBusy) {
                            // Au retour, la sélection va sur le voisin de la ligne retirée.
                            val i = LogoPacks.list.indexOfFirst { it.id == p.id }
                            pmem.last["logos"] = (LogoPacks.list.getOrNull(i + 1) ?: LogoPacks.list.getOrNull(i - 1))?.let { own(it.name) } ?: "Add a folder"
                            page = "logos"
                            logoWork("") { val m = LogoPacks.remove(ctx, p, cfgLive.ov); if (m.isNotEmpty()) { onCfg(cfgLive.copy(ov = setLogos(cfgLive.ov, m))); delay(300) }; null }
                        }
                    })
                }
                if (!p.dir) item { PInfo(own(p.src)) }
                if (logoMsg.isNotBlank()) item { PInfo(logoMsg) }
            }
        }
        "delhidden" -> {
            // Chaînes masquées gardées : versions d'une chaîne visible (SD / HD / FHD…) et versions en cours d'utilisation.
            // Calcul en arrière-plan (grosse liste) ; null = en cours.
            var split by remember { mutableStateOf<Pair<List<Channel>, Int>?>(null) }
            LaunchedEffect(all, cfg.ov, cfg.catCountry) {
                split = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) { Versions.junkHidden(all, cfg) }
            }
            val sp = split
            PanelShell("Delete hidden channels", { back() }, actions = {
                if (sp != null && sp.first.isNotEmpty()) PButton("Delete", { onCfg(cfg.copy(deleted = (cfg.deleted + sp.first.map { it.id }).distinct())); msg = "${sp.first.size} channels deleted."; page = "channels" })
                PButton("Cancel", { back() })
            }) {
                if (sp == null) item { PInfo("Checking which hidden channels are versions of your channels...") }
                else if (sp.first.isEmpty()) item { PInfo("Nothing to delete: all ${sp.second} hidden channel(s) are versions of your channels (kept for Other version).") }
                else item { PInfo("${sp.first.size} hidden channel(s) will be removed from the app and stay out after a playlist refresh." +
                    (if (sp.second > 0) " ${sp.second} kept as versions of your channels (Other version)." else "") +
                    " Your original M3U file is not changed. You can bring them back with Restore deleted channels.") }
            }
        }
        "newcat" -> PanelShell(
            "New category", { back() },
            actions = {
                PButton("Save", {
                    val v = catIn.trim()
                    if (v.isNotBlank()) {
                        val n = newCatName(cfg, v, all.map { it.cat })
                        onCfg(withCountry(cfg.copy(cats = (cfg.cats + n).distinct()), n))
                        selCat = n
                    }
                    page = "channels"
                })
                PButton("Back", { back() })
            }
        ) {
            item { PInput("Category name", catIn, { catIn = it }, autoFocus = true) }
        }
        "chlist" -> {
            val nHid = all.count { it.cat == selCat && it.hidden }
            val list = all.filter { it.cat == selCat && (chShowHid || !it.hidden) }
            val firstId = list.firstOrNull()?.id
            // Chaîne déplacée (ou masquée) dans son éditeur : au retour, la sélection va sur sa voisine (suivante, sinon précédente).
            val chReqs = remember { HashMap<Int, FocusRequester>() }
            val chOld = remember { arrayOf<List<Int>>(emptyList()) }
            val chWas = remember { arrayOfNulls<Int>(1) }
            val chNow by rememberUpdatedState(list.map { it.id })
            editCh?.let { id -> chWas[0] = id; if (list.any { it.id == id }) chOld[0] = list.map { it.id } }
            LaunchedEffect(editCh) {
                val id = chWas[0]
                if (editCh != null || id == null) return@LaunchedEffect
                chWas[0] = null
                if (id in chNow) return@LaunchedEffect
                val old = chOld[0]; val i = old.indexOf(id)
                val nb = if (i < 0) null else old.drop(i + 1).firstOrNull { it in chNow } ?: old.take(i).lastOrNull { it in chNow }
                if (nb != null) for (w in longArrayOf(120L, 250L)) {
                    kotlinx.coroutines.delay(w)
                    try { chReqs[nb]?.requestFocus() } catch (e: Exception) { }
                }
            }
            PanelShell(own(selCat), { back() }, actions = {
                if (nHid > 0) PButton(if (chShowHid) "Hide hidden" else "Show hidden ($nHid)", { chShowHid = !chShowHid })
                PButton("Back", { back() })
            }) {
                if (list.isEmpty()) item { PInfo(if (nHid > 0) "All channels here are hidden. Use Show hidden on the right." else "No channel in this category.") }
                items(list, key = { it.id }) { c ->
                    Box(Modifier.focusRequester(chReqs.getOrPut(c.id) { FocusRequester() })) { PItem(
                        own(niceName(c.name)) + if (c.hidden) "  " + tr("(hidden)") else "",
                        "EPG : ${c.epgId.ifBlank { "—" }}",
                        { editCh = c.id },
                        autoFocus = c.id == firstId, icon = c.icon
                    ) }
                }
            }
        }
        "pick_buf" -> PickList(
            "Playback buffer", BUF_OPTIONS, PlayerPrefs.str(ctx, "buf", "20"),
            { code -> PlayerPrefs.sp(ctx).edit().putString("buf", code).apply(); page = "player" },
            { page = "player" }, sub = { "Restart the app to apply" }
        )
        "pick_alang", "pick_tlang", "pick_tlang2" -> CompositionLocalProvider(LocalEdgeScroll provides false) {
            // Longues listes de langues : règle de la 4e ligne (comme les listes de chaînes).
            val key = when (page) { "pick_alang" -> "alang"; "pick_tlang2" -> "tlang2"; else -> "tlang" }
            PickList(
                when (key) { "alang" -> "Preferred audio language"; "tlang2" -> "Second subtitle language"; else -> "Subtitle language" }, LANG_OPTIONS, PlayerPrefs.str(ctx, key, ""),
                { code -> PlayerPrefs.sp(ctx).edit().putString(key, code).apply(); page = "player" },
                { page = "player" }
            )
        }
        "pick_skip" -> PickList(
            "Skip intro", listOf("button" to "Show button", "auto" to "Skip automatically", "off" to "Off"), SkipIntro.mode(ctx),
            { m -> SkipIntro.setMode(ctx, m); page = "player" },
            { page = "player" },
            sub = { m -> when (m) { "button" -> "OK skips the intro or recap of series"; "auto" -> "Skips without asking, with a short message"; else -> "Never" } }
        )
        "pick_recstart" -> PickList(
            "Start early", REC_START_OPTIONS.map { it to recStartLabel(it) }, cfg.recStart,
            { m -> onCfg(cfg.copy(recStart = m)); page = "dvr" }, { page = "dvr" }
        )
        "pick_remlead" -> PickList(
            "Show the reminder", RemCard.LEADS.map { it to "$it min before" }, cfg.remLead,
            { m -> onCfg(cfg.copy(remLead = m)); page = "dvr" }, { page = "dvr" }
        )
        "pick_recstop" -> PickList(
            "Stop late", REC_STOP_OPTIONS.map { it to recStopLabel(it) }, cfg.recStop,
            { m -> onCfg(cfg.copy(recStop = m)); page = "dvr" }, { page = "dvr" }
        )
        "player" -> CompositionLocalProvider(LocalEdgeScroll provides false, LocalGlide provides true) { PanelShell("Player", { back() }, actions = { PButton("Done", { back() }) }) {
            // Une ligne par réglage : valeur à droite (OK ouvre la liste) ou interrupteur.
            // Saut du timeshift (⏪ ⏩ en direct) : réglage du lecteur, comme dans Sparkle / TiviMate (avant : page Remote control).
            item { PHeader("Live TV") }
            wakeItems()
            item { PSwitch("Start on the last channel", "Full screen when the app opens", cfg.startLast, { onCfg(cfg.copy(startLast = !cfg.startLast)) }) }
            item { PSwitch("Switch version automatically", "When a channel stops working", cfg.autoVer, { onCfg(cfg.copy(autoVer = !cfg.autoVer)) }) }
            // La même minuterie que dans le lecteur (une seule pour toute l'app).
            item { PValue("Sleep timer", if (SleepTimer.choice == SleepTimer.OFF || SleepTimer.at <= 0L) "Off" else "Stops at " + hm(SleepTimer.at), { page = "sleep" }) }
            item { PValue("Timeshift jump", KeyMap.tsLabel(KeyMap.tsJump(ctx)), { page = "pick_tsjump" }) }
            item { PHeader("Video") }
            item { PValue("Video decoder", if (PlayerPrefs.str(ctx, "vdec", "hw") == "sw") "Software" else "Hardware", { page = "pick_vdec" }) }
            item { PValue("Playback buffer", (PlayerPrefs.str(ctx, "buf", "20").toIntOrNull() ?: 20).toString() + " s", { page = "pick_buf" }) }
            item { PrefSwitch("Auto frame rate", "", "afr", true) }
            item { PHeader("Audio") }
            item {
                val ap = remember { ctx.getSharedPreferences("iptv_audio", android.content.Context.MODE_PRIVATE) }
                var pt by remember { mutableStateOf(ap.getBoolean("pt", false)) }
                PSwitch("Audio passthrough", "", pt, {
                    pt = !pt
                    ap.edit().putBoolean("pt", pt).apply()
                })
            }
            item { NightSwitch() }
            item { PValue("Audio decoder", if (PlayerPrefs.str(ctx, "adec", "hw") == "sw") "Software" else "Hardware", { page = "pick_adec" }) }
            item { PValue("Preferred audio language", langLabel(PlayerPrefs.str(ctx, "alang", "")), { page = "pick_alang" }) }
            item { PHeader("Replay") }
            item { PValue("Extra time after the programme", if (Catchup.padMin == 0) "Off" else "+${Catchup.padMin} min", { page = "pick_pad" }) }
            item { PHeader("Subtitles") }
            item { PValue("Subtitle language", langLabel(PlayerPrefs.str(ctx, "tlang", "")), { page = "pick_tlang" }) }
            // OpenSubtitles (VOD) : 2e langue cherchée, et téléchargement automatique quand le film n'a rien dans ces langues.
            item { PValue("Second subtitle language", langLabel(PlayerPrefs.str(ctx, "tlang2", "")), { page = "pick_tlang2" }) }
            item { PrefSwitch("Auto-download subtitles", "When a film has none in your languages", "osauto", false) }
            item { PHeader("Films and series") }
            // Séries VOD : horaires communautaires (IntroDB).
            item { PValue("Skip intro", SkipIntro.label(SkipIntro.mode(ctx)), { page = "pick_skip" }) }
            item { PrefSwitch("Show age rating", "For a few seconds at the start", "agenote", true) }
            item { PHeader("Advanced") }
            item { PrefSwitch("Allow insecure streams", "", "insecure", false) }
        } }
        "sleep" -> PanelShell("Sleep timer", { back() }) {
            val on = SleepTimer.choice
            // « When this video ends » n'existe que dans le lecteur : ici, aucune vidéo n'est ouverte.
            item { PRadio("Off", "", on == SleepTimer.OFF, { SleepTimer.set(SleepTimer.OFF) }, autoFocus = on <= 0 && on != SleepTimer.END) }
            if (on == SleepTimer.END) item { PRadio("At the end of this programme", "Stops at " + hm(SleepTimer.at), true, { }, autoFocus = true) }
            sleepMinutes()
        }
        "lock" -> LockPage(cfg, onCfg, { back() }) { page = it }
        "lock_tv" -> {
            // Catégories visibles seulement (une catégorie masquée n'est nulle part) ; celles déjà verrouillées restent dans la liste.
            val l = remember(all) { all.filter { !it.hidden }.map { it.cat }.distinct() }
            LockList("Channel categories", l.map { Triple(it, it, countryLabel(countryOf(it, cfg))) }, cfg.lockCats.toSet(), "", { back() }) { k, on ->
                onCfg(cfg.copy(lockCats = if (on) (cfg.lockCats + k).distinct() else cfg.lockCats - k))
            }
        }
        "lock_mv", "lock_sr" -> {
            val kind = if (page == "lock_sr") "series" else "movie"
            var l by remember(page) { mutableStateOf<List<Triple<String, String, String>>?>(null) }
            LaunchedEffect(page) { l = vodCatList(ctx, kind, cfg) }
            LockList(if (kind == "series") "Series categories" else "Movie categories", l, VodPrefs.lockCats,
                if (kind == "series") "Open Series once first: the list comes from there." else "Open Movies once first: the list comes from there.", { back() }) { k, on -> VodPrefs.lockCat(ctx, k, on) }
        }
        // Listes de choix du lecteur (la remarque "redémarrer l'app" est ici, sous les choix).
        "pick_vdec", "pick_adec" -> {
            val key = if (page == "pick_vdec") "vdec" else "adec"
            PickList(
                if (key == "vdec") "Video decoder" else "Audio decoder", listOf("hw" to "Hardware", "sw" to "Software"),
                PlayerPrefs.str(ctx, key, "hw"),
                { code -> PlayerPrefs.sp(ctx).edit().putString(key, code).apply(); page = "player" },
                { page = "player" }, sub = { "Restart the app to apply" }
            )
        }
        "pick_pad" -> PickList(
            "Extra time after the programme", listOf(0, 5, 10, 15, 20, 30).map { it to (if (it == 0) "Off" else "+$it min") }, Catchup.padMin,
            { m -> Catchup.setPad(ctx, m); page = "player" }, { page = "player" },
            sub = { "If the guide is late, the end isn't cut off" }
        )
        "dvr" -> {
            val noOver = remember { !MiniTv.canDraw(ctx) }
            PanelShell("Recording", { back() }, actions = { PButton("Done", { back() }) }) {
            item {
                PItem(
                    "Folder", folderName(ctx, cfg.dvrUri).let { if (cfg.dvrUri.isNotBlank() && " · " in it) it.substringBefore(" · ") + " · " + own(it.substringAfter(" · ")) else it },
                    {
                        try { treePicker.launch(null) } catch (ex: Exception) { msg = "No folder picker on this TV: internal storage is used." }
                    }, autoFocus = true
                )
            }
            item { PValue("Series", if (cfg.series.isEmpty()) "None yet" else "${cfg.series.size}", { page = "series" }) }
            item { PHeader("Safety margin") }
            item { PValue("Start early", recStartLabel(cfg.recStart), { page = "pick_recstart" }) }
            item { PValue("Stop late", recStopLabel(cfg.recStop), { page = "pick_recstop" }) }
            item { PHeader("Reminders") }
            item { PValue("Show the reminder", "${cfg.remLead} min before", { page = "pick_remlead" }) }
            // Sans l'autorisation, le rappel ne se voit que dans Elite TV.
            // Reste en place une fois l'autorisation donnée : la sélection ne se perd pas.
            if (noOver) item {
                var ok by remember { mutableStateOf(MiniTv.canDraw(ctx)) }
                LaunchedEffect(Unit) { while (!ok) { delay(700); ok = MiniTv.canDraw(ctx) } }
                PItem("Show it over other apps too", if (ok) "Allowed" else "Allow Elite TV in: Display over other apps", { if (!ok) WakeStart.allow(ctx) })
            }
            if (msg.isNotBlank()) item { PInfo(msg) }
        }
        }
        "series" -> PanelShell("Series recordings", { back() }, actions = { PButton("Back", { back() }) }) {
            if (cfg.series.isEmpty()) item { PInfo("No series yet. Open a programme in the guide and choose Record series.") }
            items(cfg.series) { r ->
                PItem(own(r.title), own(niceName(r.chName)) + " · OK to stop recording this series", { onCfg(cfg.copy(series = cfg.series.filter { it != r })) })
            }
        }
        "recs" -> PanelShell("Recordings and reminders", { back() }, actions = { PButton("Back", { back() }) }) {
            if (recs.isEmpty()) item { PInfo("Nothing scheduled yet. In the guide, select a future programme to record it or set a reminder.") }
            items(recs.sortedByDescending { it.start }, key = { it.id }) { r ->
                val st = when (r.state) {
                    "scheduled" -> "Scheduled"
                    "recording" -> "Recording…"
                    "done" -> if (r.kind == "rec") "Saved" else "Reminder done"
                    else -> "Failed: " + r.note
                }
                PItem(
                    own((if (r.kind == "rec") "● " else "⏰ ") + r.title),
                    own(niceName(r.chName)) + " · " + SimpleDateFormat("dd MMM HH:mm", Lang.loc).format(Date(r.start)) + " · " + st,
                    { selRec = r; page = "rec_menu" }
                )
            }
        }
        "rec_menu" -> {
            val r = recs.firstOrNull { it.id == selRec?.id }
            if (r == null) {
                page = "recs"
            } else {
                PanelShell(own(r.title), { back() }, actions = { PButton("Back", { back() }) }) {
                    item { PInfo(own(niceName(r.chName)) + " · " + hm(r.start) + " - " + hm(r.stop)) }
                    if (r.state == "done" && r.kind == "rec" && r.path.isNotBlank()) {
                        item { PItem("Play", "", { onRecAct("play", r.id) }, autoFocus = true, leading = { f -> VMenuIcon("play", f) }) }
                    }
                    if (r.state == "recording") {
                        item { PItem("Stop recording", "", { onRecAct("stop", r.id) }, autoFocus = true, leading = { f -> VMenuIcon("stop", f) }) }
                    }
                    if (r.state == "scheduled") {
                        item { PItem(if (r.kind == "rec") "Cancel recording" else "Remove reminder", "", { onRecAct("cancel", r.id); page = "recs" }, autoFocus = true, leading = { f -> VMenuIcon(if (r.kind == "rec") "unrec" else "unbell", f) }) }
                    }
                    if (r.state == "done" || r.state == "failed") {
                        item { PItem("Delete", if (r.path.isNotBlank()) "Also deletes the file" else "", { onRecAct("delete", r.id); page = "recs" }, autoFocus = r.state == "failed", leading = { f -> VMenuIcon("clear", f) }) }
                    }
                    if (r.state == "failed") item { PInfo(r.note, true) }
                }
            }
        }
        // Langue : celle de l'appareil, ou une langue choisie (chacune écrite dans sa langue).
        "pick_lang" -> PickList(
            "Language", Lang.ALL.map { it.first to own(it.second) }, Lang.code,
            { v -> Lang.set(ctx, v); page = "display" }, { page = "display" }
        )
        "display" -> PanelShell("Display", { back() }, actions = { PButton("Done", { back() }) }) {
            item { PValue("Theme", when (Th.mode) { 7 -> "High Contrast"; 14 -> "Neon"; 15 -> "Caravaggio"; else -> "Original" }, { page = "theme" }, autoFocus = true) }
            item { PValue("Language", own(Lang.ALL.first { it.first == Lang.code }.second), { page = "pick_lang" }) }
            item {
                val shown = RailPrefs.ALL.count { it !in RailPrefs.hidden }
                PValue("Left menu", "$shown of ${RailPrefs.ALL.size} pages", { moving = ""; page = "menus" })
            }
            // Présentations : liste, vignettes, cartes horizontales.
            item { PValue("Channel list style", CHSEL_NAMES[chSelMode()], { page = "pick_chsel" }) }
            // Guide : ce qui s'affiche dans la colonne des chaînes.
            item { PValue("Guide channel column", GCH_NAMES[Th.guideCh.coerceIn(0, 2)], { page = "pick_gch" }) }
            item { PrefSwitch("Preview in Search", "Needs 2 connections", "cardPreview", true) }
            item { PHeader("Online services") }
            item {
                // Clés des services d'infos en ligne (TMDB, OMDb, OpenSubtitles), regroupées sur une page.
                val n = listOf(Tmdb.key(ctx).isNotBlank(), Scores.omdbKey(ctx).isNotBlank(), OpenSubs.ready(ctx)).count { it }
                PValue2("Pictures, scores, subtitles", "$n of 3 set") { page = "online" }
            }
        }
        // Menu de gauche : OK affiche / cache ; appui long sur OK = déplacer (Haut / Bas, puis OK).
        // Pages du menu de gauche : règle de la 4e ligne, défilement doux.
        "menus" -> CompositionLocalProvider(LocalEdgeScroll provides false) { PanelShell(
            "Menu", { if (moving.isNotEmpty()) moving = "" else page = "display" },
            actions = { PButton("Done", { moving = ""; page = "display" }) },
            follow = RailPrefs.order, followIndex = if (moving.isEmpty()) -1 else RailPrefs.order.indexOf(moving) + 2
        ) {
            item { PInfo("OK: show or hide. Long press OK to move a page, then Up / Down and OK to drop it. Home, Settings and Exit always stay.") }
            item { PItem("Home", "Always shown, always first", { }) }
            itemsIndexed(RailPrefs.order, key = { _, k -> k }) { i, k ->
                val on = k !in RailPrefs.hidden
                val mv = moving == k
                // armed : le relâchement de l'appui long qui lance le déplacement ne doit pas le terminer.
                val armed = remember(k) { booleanArrayOf(false) }
                val mpl = LocalPanelList.current
                Box(Modifier.flip(mpl, k, mv).onPreviewKeyEvent {
                    if (!mv) { armed[0] = false; false }
                    else when (it.key) {
                        Key.DirectionUp -> { if (it.type == KeyEventType.KeyDown && (it.nativeKeyEvent.repeatCount == 0 || mpl?.settled != false)) RailPrefs.move(ctx, k, -1); true }
                        Key.DirectionDown -> { if (it.type == KeyEventType.KeyDown && (it.nativeKeyEvent.repeatCount == 0 || mpl?.settled != false)) RailPrefs.move(ctx, k, 1); true }
                        Key.DirectionCenter, Key.Enter, Key.NumPadEnter -> {
                            // Seulement un vrai nouvel appui (pas les répétitions de l'appui long qui vient de lancer le déplacement) :
                            // sinon, relâcher OK terminait aussitôt le déplacement (il fallait garder OK enfoncé).
                            if (it.type == KeyEventType.KeyDown && it.nativeKeyEvent.repeatCount == 0) armed[0] = true
                            else if (armed[0]) { armed[0] = false; moving = "" }
                            true
                        }
                        else -> false
                    }
                }) {
                    PSwitch(
                        (if (mv) "↕  " else "${i + 1}.  ") + (RailPrefs.LABELS[k] ?: k),
                        if (mv) "Moving: Up / Down, then OK" else if (on) "Shown" else "Hidden",
                        on, { if (mv) moving = "" else RailPrefs.toggle(ctx, k) },
                        autoFocus = i == 0, onLong = { moving = k }
                    )
                }
            }
            item { PSwitch("Country button", "Above Settings", RailPrefs.country, { RailPrefs.toggleCountry(ctx) }) }
            item { PItem("Settings and Exit", "Always shown at the bottom", { }) }
            item { PItem("Reset menu", "All pages shown, original order", { moving = ""; RailPrefs.reset(ctx) }) }
        } }
        "pick_gch" -> PickList(
            "Guide channel column", listOf(0 to GCH_NAMES[0], 1 to GCH_NAMES[1], 2 to GCH_NAMES[2]), Th.guideCh.coerceIn(0, 2),
            { m -> Th.setGuideCh(ctx, m); page = "display" },
            { page = "display" },
            sub = { m -> when (m) { 0 -> "Logo and name side by side"; 1 -> "Bigger names, no logos"; else -> "Bigger logos, no names" } }
        )
        "pick_chsel" -> PanelShell(
            "Channel list style", { page = "display" }, scrollTo = 0,
            // Aperçu fixe en haut (ne défile pas avec les choix) : jamais coupé.
            top = { ChSelPreview(if (chFoc >= 0) chFoc else chSelMode()) }
        ) {
            // « List with thumbnails » (1) retiré.
            for (m in listOf(0, 2, 3)) item {
                PRadio(
                    CHSEL_NAMES[m], when (m) { 0 -> "Up next as a list"; 1 -> "Up next with thumbnails"; 2 -> "Programme pictures at the bottom, categories below"; 3 -> "Logos on the left, a full page to read"; else -> "" },
                    m == chSelMode(),
                    {
                        Th.setStrip(ctx, m == 2)
                        Th.setPage(ctx, m == 3)
                        if (m < 2) Th.setUpList(ctx, m == 0)
                        chFoc = -1
                        page = "display"
                    },
                    autoFocus = m == chSelMode(), onFocus = { chFoc = m }
                )
            }
        }
        "theme" -> {
            // Aperçu en direct : l'app change de thème quand on passe sur un choix ; OK garde, Retour annule.
            if (themeKeep < 0) themeKeep = Th.mode
            fun leave() { if (themeKeep >= 0) Th.mode = themeKeep; themeKeep = -1; page = "display" }
            BackHandler { leave() }
            val opts = listOf(
                Triple(2, "Original", "Pure black background, theme-coloured selections"),
                Triple(7, "High Contrast", "Near-black, solid white selections"),
                Triple(14, "Neon", "Black, straight lines, lime selections"),
                Triple(15, "Caravaggio", "Light out of the dark, white chalk, red cloth")
            )
            PanelShell("Theme", { leave() }, false) {
                item { PInfo("Move through the themes to preview them live. OK keeps it, Back cancels.") }
                for ((m, n, d) in opts) item {
                    PRadio(n, d, themeKeep == m, { Th.set(ctx, m); themeKeep = -1; page = "display" }, autoFocus = themeKeep == m, onFocus = { Th.mode = m })
                }
            }
        }
        "city" -> PanelShell(
            "Weather", { back() },
            actions = {
                PButton("Save", { onCfg(cfg.copy(city = cityIn.trim())); page = "display" })
                PButton("Back", { back() })
            }
        ) {
            item { PInput("City (empty = off)", cityIn, { cityIn = it }, autoFocus = true) }
        }
        else -> PanelShell("About", { back() }, actions = { PButton("Back", { back() }) }) {
            item {
                // Date de fabrication (écrite par la compilation) : on sait toujours quelle version est testée.
                val v = remember { try { ctx.packageManager.getPackageInfo(ctx.packageName, 0).versionName.orEmpty() } catch (e: Exception) { "" } }
                PInfo("Elite TV · version $v")
            }
            // Mise à jour : une seule ligne, qui change de nom selon l'état (la sélection reste dessus).
            item(key = "upd") {
                val sc = rememberCoroutineScope()
                LaunchedEffect(Unit) { kotlinx.coroutines.delay(600); if (Updater.state != "new" && Updater.state != "load") Updater.check(ctx) }
                val st = Updater.state
                PItem(
                    if (st == "new") "Install the new version" else if (st == "load") "Downloading…" else "Check for updates",
                    when (st) {
                        "check" -> "Checking…"
                        "ok" -> "The app is up to date"
                        "load" -> "${Updater.pct} %"
                        "new" -> Updater.msg.ifEmpty { Updater.label() }
                        "err" -> Updater.msg
                        else -> ""
                    },
                    { sc.launch { if (Updater.state == "new") Updater.install(ctx) else Updater.check(ctx) } }
                )
            }
        }
    }
    } }

    val ec = editCh
    if (ec != null) ChannelEditor(ec, all, cfg, guide, onCfg, quick = false) { editCh = null }
    val ecat = editCatName
    if (ecat != null) CategoryEditor(ecat, all, cfg, onCfg) { editCatName = null }
}

// Présentation de la liste des chaînes : 0 liste, 1 liste avec vignettes, 2 cartes horizontales.
private val GCH_NAMES = listOf("Logos and names", "Names only", "Logos only")
private val CHSEL_NAMES = listOf("List", "List with thumbnails", "Horizontal cards", "Reading page")
private fun chSelMode(): Int = if (Th.page) 3 else if (Th.strip) 2 else 0



// Petit schéma de la présentation des chaînes (liste, liste + vignettes, cartes horizontales).
@Composable
fun ChSelPreview(m: Int) {
    val line = Th.text.copy(alpha = 0.55f)
    val dim = Th.text.copy(alpha = 0.22f)
    val pic = Th.sel.copy(alpha = 0.55f)
    Box(
        Modifier.fillMaxWidth().padding(vertical = 6.dp).height(150.dp).clip(RoundedCornerShape(10.dp))
            .background(Color(0xFF2B4A36)).softEdge(RoundedCornerShape(10.dp), Th.divider)
    ) {
        if (m == 2) {
            // Cartes horizontales : infos en haut à gauche, cartes et catégories en bas
            Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0f to Th.night(0x55), 0.5f to Th.night(0x22), 1f to Th.night(0xEE))))
            Column(Modifier.padding(start = 12.dp, top = 12.dp)) {
                Box(Modifier.width(70.dp).height(6.dp).clip(RoundedCornerShape(3.dp)).background(line))
                Spacer(Modifier.height(5.dp))
                Box(Modifier.width(120.dp).height(4.dp).clip(RoundedCornerShape(2.dp)).background(dim))
                Spacer(Modifier.height(3.dp))
                Box(Modifier.width(110.dp).height(4.dp).clip(RoundedCornerShape(2.dp)).background(dim))
            }
            Row(Modifier.align(Alignment.BottomStart).padding(start = 10.dp, bottom = 22.dp), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.Bottom) {
                for (i in 0..5) Box(
                    Modifier.width(48.dp).height(if (i == 1) 38.dp else 32.dp).clip(RoundedCornerShape(5.dp))
                        .background(if (i == 1) Th.text else pic)
                )
            }
            Row(Modifier.align(Alignment.BottomStart).padding(start = 10.dp, bottom = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                for (i in 0..5) Box(Modifier.width(30.dp).height(4.dp).clip(RoundedCornerShape(2.dp)).background(if (i == 1) line else dim))
            }
        } else if (m == 3) {
            // La page : logos et leur barre à gauche, texte au milieu, image en bas à droite
            Box(Modifier.fillMaxSize().background(Brush.horizontalGradient(0f to Th.night(0xEE), 0.6f to Th.night(0xCC), 1f to Th.night(0x33))))
            Row(Modifier.fillMaxSize().padding(10.dp)) {
                Column(Modifier.width(46.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    for (i in 0..5) Column(
                        Modifier.width(42.dp).height(17.dp).then(if (i == 2) Modifier.border(1.5.dp, Th.sel, RoundedCornerShape(4.dp)) else Modifier),
                        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center
                    ) {
                        Box(Modifier.width(22.dp).height(6.dp).clip(RoundedCornerShape(2.dp)).background(if (i == 2) Th.text else line))
                        Box(Modifier.padding(top = 2.dp).width(22.dp).height(1.5.dp).background(dim)) { Box(Modifier.width((6 + i * 3).dp).fillMaxHeight().background(Th.bar)) }
                    }
                }
                Column(Modifier.padding(start = 14.dp, top = 4.dp).weight(1f).fillMaxHeight()) {
                    Box(Modifier.width(110.dp).height(8.dp).clip(RoundedCornerShape(3.dp)).background(line))
                    for (i in 0..4) Box(Modifier.padding(top = if (i == 0) 9.dp else 5.dp).width((150 - (i % 3) * 14).dp).height(4.dp).clip(RoundedCornerShape(2.dp)).background(dim))
                    Spacer(Modifier.weight(1f))
                    for (i in 0..2) Box(Modifier.padding(top = 5.dp).width((110 - i * 12).dp).height(4.dp).clip(RoundedCornerShape(2.dp)).background(dim))
                }
                Box(Modifier.align(Alignment.Bottom).width(62.dp).height(35.dp).clip(RoundedCornerShape(4.dp)).background(pic))
            }
        } else {
            // Listes : colonne des chaînes à gauche, détails et "Up next" à droite
            Row(Modifier.fillMaxSize().background(Th.night(0xDD)).padding(10.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                    for (i in 0..6) Row(
                        Modifier.fillMaxWidth().height(13.dp).clip(RoundedCornerShape(3.dp)).background(if (i == 2) Th.text else dim),
                        verticalAlignment = Alignment.CenterVertically
                    ) { Box(Modifier.padding(start = 3.dp).width(14.dp).height(8.dp).clip(RoundedCornerShape(2.dp)).background(if (i == 2) (if (Th.white) Color.White else Color(0xFF161C27)) else line)) }
                }
                Column(Modifier.weight(1.2f).fillMaxHeight()) {
                    Row {
                        Column(Modifier.weight(1f)) {
                            Box(Modifier.width(60.dp).height(6.dp).clip(RoundedCornerShape(3.dp)).background(line))
                            Spacer(Modifier.height(4.dp))
                            Box(Modifier.width(80.dp).height(4.dp).clip(RoundedCornerShape(2.dp)).background(dim))
                        }
                        Box(Modifier.width(44.dp).height(26.dp).clip(RoundedCornerShape(4.dp)).background(pic))
                    }
                    // "Up next" en bas, comme dans la vraie liste
                    Spacer(Modifier.weight(1f))
                    if (m == 0) {
                        for (i in 0..4) {
                            if (i > 0) Spacer(Modifier.height(5.dp))
                            Box(Modifier.fillMaxWidth(0.9f).height(4.dp).clip(RoundedCornerShape(2.dp)).background(dim))
                        }
                    } else {
                        Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                            for (i in 0..2) Box(Modifier.weight(1f).height(36.dp).clip(RoundedCornerShape(4.dp)).background(pic))
                        }
                    }
                }
            }
        }
    }
}


// Case à cocher des listes de choix (logos…) : contour clair, coche sombre quand elle est cochée.
@Composable
fun PTick(on: Boolean, focused: Boolean) {
    val col = if (focused && Th.solidFocus) Th.focusText else Th.text
    Box(Modifier.size(22.dp).clip(RoundedCornerShape(5.dp)).softEdge(RoundedCornerShape(5.dp), col, 2.dp)
        .background(if (on) col else Color.Transparent), contentAlignment = Alignment.Center) {
        if (on) Text("\u2713", color = if (focused && Th.solidFocus) Th.focusBg else Th.bgBottom, fontSize = 15.sp, fontWeight = FontWeight.Bold)
    }
}
