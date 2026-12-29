package com.example.iptvtv

import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

// Menu vertical à gauche (remplace l'en-tête horizontal) : fin avec les icônes,
// il s'ouvre avec les noms dès qu'il reçoit la sélection (Gauche depuis le bord de l'écran).
val RAIL_W = 84.dp
val RAIL_OPEN = 214.dp

// Navigation et pays, fournis par l'activité (mêmes actions sur tous les écrans).
object RailNav {
    var go: (String) -> Unit = {}
    var hasReplay = false
    var hasVod = false
    var countryName = ""
    var onCountry: () -> Unit = {}
    // Élément du menu à re-sélectionner au retour (ex. Recherche → Retour : la sélection revient sur Recherche).
    var back = ""
    // Ouvre le menu sur l'écran en cours (Retour en haut de Films / Séries).
    var focusMenu: (() -> Unit)? = null
    // Met la sélection sur un élément du menu (ex. « settings » à la fermeture des Réglages ouverts par-dessus Films / Séries).
    var focusItem: ((String) -> Unit)? = null
    // Dernier appui Haut / Bas dans le guide : juste après, le menu ne prend pas la sélection (seul Gauche l'ouvre).
    var vKeyAt = 0L
    // Gauche maintenue : on s'arrête au début de la rangée, le menu ne s'ouvre que sur un nouvel appui.
    var leftHeld = false
    // En quittant le menu (Droite / Retour) : l'écran remet la sélection où elle était (vrai si c'est fait).
    var returnFocus: (() -> Boolean)? = null
    // Le menu a la sélection (l'accueil ne doit pas la lui reprendre).
    var hasFocus = false
    // Menu ouvert (élargi) : le guide glisse vers la droite.
    val open = androidx.compose.runtime.mutableStateOf(false)
    // Réglages ouverts par-dessus l'écran : quand leur page change, la sélection passe un instant par ce menu (caché derrière) ;
    // il ne s'ouvre pas, ne s'allume pas et ne répond pas (sinon il clignotait, ex. OK maintenu sur une source).
    val over = androidx.compose.runtime.mutableStateOf(false)
    // Le menu vient de s'ouvrir sur l'icône d'un écran quitté (Recherche, Réglages…) : Retour le referme sur l'écran affiché.
    var returning = false
}

private class RailItem(val key: String, val label: String, val glyph: Int)

// Menus visibles et leur ordre (Réglages > Affichage > Menu). Accueil, Réglages et Quitter sont toujours là.
object RailPrefs {
    val ALL = listOf("guide", "sports", "replay", "movies", "series", "recs", "multi", "search")
    val LABELS = mapOf("guide" to "Guide", "sports" to "Football", "replay" to "Replay", "movies" to "Movies", "series" to "Series", "recs" to "Recordings", "multi" to "Multiview", "search" to "Search")
    val GLYPHS = mapOf("guide" to 1, "sports" to 16, "replay" to 4, "movies" to 14, "series" to 15, "recs" to 2, "multi" to 3, "search" to 10)
    var order by mutableStateOf(ALL)
    var hidden by mutableStateOf(setOf<String>())
    var country by mutableStateOf(true)
    private var loaded = false
    private fun sp(c: android.content.Context) = c.getSharedPreferences("rail", 0)
    fun load(c: android.content.Context) {
        if (loaded) return
        loaded = true
        val p = sp(c)
        // Ancienne entrée unique "vod" : remplacée par Films puis Séries, au même endroit.
        val o = p.getString("order", "")!!.split(",").flatMap { if (it == "vod") listOf("movies", "series") else listOf(it) }.filter { it in ALL }.distinct()
        // Nouveaux menus : placés à leur place par défaut (Sports après Guide), pas à la fin.
        val miss = ALL.filter { it !in o }
        order = if (o.isEmpty()) ALL else miss.fold(o) { acc, k ->
            val prev = ALL.subList(0, ALL.indexOf(k)).lastOrNull { it in acc }
            if (prev == null) listOf(k) + acc else acc.toMutableList().also { it.add(acc.indexOf(prev) + 1, k) }
        }
        hidden = p.getString("hidden", "")!!.split(",").flatMap { if (it == "vod") listOf("movies", "series") else listOf(it) }.filter { it in ALL }.toSet()
        country = p.getBoolean("country", true)
    }
    private fun save(c: android.content.Context) {
        sp(c).edit().putString("order", order.joinToString(",")).putString("hidden", hidden.joinToString(",")).putBoolean("country", country).apply()
    }
    fun toggle(c: android.content.Context, k: String) { hidden = if (k in hidden) hidden - k else hidden + k; save(c) }
    fun toggleCountry(c: android.content.Context) { country = !country; save(c) }
    fun move(c: android.content.Context, k: String, d: Int) {
        val i = order.indexOf(k); val j = i + d
        if (i < 0 || j < 0 || j >= order.size) return
        order = order.toMutableList().also { val t = it[i]; it[i] = it[j]; it[j] = t }
        save(c)
    }
    fun reset(c: android.content.Context) { order = ALL; hidden = emptySet(); country = true; save(c) }
}

@OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
@Composable
fun SideRail(active: String, countryName: String? = null, onCountry: (() -> Unit)? = null) {
    val fm = LocalFocusManager.current
    var foc by remember { mutableStateOf(false) }
    val open = foc && !RailNav.over.value
    androidx.compose.runtime.SideEffect { if (RailNav.open.value != open) RailNav.open.value = open }
    val w by animateDpAsState(if (open) RAIL_OPEN else RAIL_W, label = "railw")
    val dim by animateFloatAsState(if (open) 1f else 0f, label = "raildim")
    val ctx = androidx.compose.ui.platform.LocalContext.current
    remember { RailPrefs.load(ctx); 0 }
    val cName = countryName ?: RailNav.countryName
    val cAct = onCountry ?: RailNav.onCountry
    val top = buildList {
        add(RailItem("home", "Home", 0))
        // Ordre et visibilité choisis dans les réglages ; Replay / Films seulement s'ils existent.
        for (k in RailPrefs.order) {
            if (k in RailPrefs.hidden) continue
            if (k == "replay" && !RailNav.hasReplay) continue
            if ((k == "movies" || k == "series") && !RailNav.hasVod) continue
            add(RailItem(k, RailPrefs.LABELS[k] ?: k, RailPrefs.GLYPHS[k] ?: 0))
        }
    }
    val bottom = buildList {
        if (cName.isNotBlank() && RailPrefs.country) add(RailItem("country", cName, 12))
        add(RailItem("settings", "Settings", 11))
        // Quitter l'app (sans confirmation) : remplace la double pression sur Retour.
        add(RailItem("exit", "Exit", 13))
    }
    val reqs = remember { HashMap<String, FocusRequester>() }
    fun req(k: String) = reqs.getOrPut(k) { FocusRequester() }
    // L'écran en cours a été masqué dans les réglages (ex. on est sur Replay et on masque Replay) : son icône n'existe plus,
    // le menu s'ouvre alors sur Accueil (sinon la sélection ne pouvait plus entrer dans le menu : bloqué sur l'écran).
    val act = if (top.any { it.key == active } || bottom.any { it.key == active }) active else "home"

    DisposableEffect(act) {
        val f = { if (!RailNav.leftHeld) try { req(act).requestFocus() } catch (e: Exception) { } ; Unit }
        RailNav.focusMenu = f
        val fi: (String) -> Unit = { k -> try { req(k).requestFocus() } catch (e: Exception) { } }
        RailNav.focusItem = fi
        onDispose { if (RailNav.focusMenu === f) RailNav.focusMenu = null; if (RailNav.focusItem === fi) RailNav.focusItem = null }
    }
    // Menu fermé avec l'écran : il n'a plus la sélection.
    DisposableEffect(Unit) { onDispose { RailNav.hasFocus = false; RailNav.open.value = false } }
    // Retour d'un écran ouvert depuis le menu : la sélection revient sur cet élément.
    // (Recherche, Multiview, Réglages → Retour : le menu s'ouvre sur leur icône, comme Netflix / Google TV ; Retour encore = l'Accueil.)
    // Essais rapprochés dès l'arrivée : l'accueil ne prend plus la sélection avant (plus d'éclair sur la 1re carte).
    LaunchedEffect(Unit) {
        val b = RailNav.back
        if (b == active) RailNav.back = ""
        else if (b.isNotEmpty()) {
            for (k in 0 until 24) {
                delay(40)
                try { req(b).requestFocus() } catch (e: Exception) { }
                if (RailNav.hasFocus) { RailNav.returning = true; break }
            }
            RailNav.back = ""
        }
    }
    // Sortie du menu : retour exactement sur l'élément quitté (pas sur celui qui est à la même hauteur).
    fun backToScreen() { if (RailNav.returnFocus?.invoke() != true) fm.moveFocus(FocusDirection.Right) }
    fun pick(k: String) {
        when (k) {
            "country" -> cAct()
            active -> backToScreen()
            else -> { RailNav.back = k; RailNav.go(k) }
        }
    }

    BoxWithConstraints(Modifier.fillMaxSize()) {
        // Hauteur des lignes : réduite quand il y a beaucoup de menus, pour que Réglages et Quitter restent visibles.
        val rows = top.size + bottom.size
        val rowH = ((maxHeight - 12.dp - 16.dp - 50.dp - 9.dp) / rows - 2.dp).coerceIn(28.dp, 38.dp)
        // Menu ouvert : l'écran s'assombrit derrière
        if (dim > 0.01f) Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.55f * dim)))
        Column(
            Modifier.fillMaxHeight().width(w)
                // Caravage : sur ces écrans, la lumière du fond passe derrière le menu fermé.
                .then(if (Th.atelier && !open && active in setOf("home", "movies", "series")) Modifier else Modifier.background(if (open) Th.header else Th.headerP))
                .then(if (open) Modifier.paper() else Modifier)
                .onFocusChanged { foc = it.hasFocus; RailNav.hasFocus = it.hasFocus; if (!it.hasFocus) RailNav.returning = false }
                // En entrant dans le menu : la sélection va sur l'écran en cours (Accueil sur l'accueil), pas sur l'élément le plus proche ;
                // au retour de Recherche / Réglages / Multiview : sur leur icône (sinon cette règle renvoyait la sélection sur Accueil).
                .focusProperties { enter = { d ->
                    if (d == FocusDirection.Left && RailNav.leftHeld) FocusRequester.Cancel
                    else if (d != FocusDirection.Left && System.currentTimeMillis() - RailNav.vKeyAt < 700) FocusRequester.Cancel
                    else reqs[RailNav.back.takeIf { it.isNotEmpty() && it != active && (top.any { t -> t.key == it } || bottom.any { t -> t.key == it }) } ?: act] ?: FocusRequester.Default
                } }
                // Sans groupe de focus, la règle "enter" n'était pas appliquée : Gauche allait sur l'élément à la même hauteur (Recherche).
                .focusGroup()
                .onPreviewKeyEvent {
                    if (RailNav.over.value) return@onPreviewKeyEvent false
                    // Retour (ou Droite) : on referme le menu et on revient sur l'écran.
                    // Retour dans le menu : vers l'Accueil (le haut de l'app) ; sur l'Accueil, le menu se referme.
                    // (Avant : Retour refermait le menu sur l'écran, dont Retour rouvrait le menu… sans fin.)
                    if (it.key == Key.Back || it.key == Key.Escape) {
                        // Menu ouvert au retour de Recherche / Réglages : Retour le referme sur l'écran (sélection là où on l'avait laissée).
                        if (it.type == KeyEventType.KeyUp) {
                            if (active == "home" || RailNav.returning) { RailNav.returning = false; backToScreen() }
                            else { RailNav.back = "home"; RailNav.go("home") }
                        }
                        true
                    } else if (it.key == Key.DirectionRight) {
                        if (it.type == KeyEventType.KeyDown) backToScreen()
                        true
                    } else false
                }
                // Marge du bas un peu plus grande : l'heure n'est jamais coupée par le bord de l'écran.
                .padding(start = 14.dp, end = 14.dp, top = 12.dp, bottom = 16.dp)
        ) {
            Row(Modifier.padding(start = 6.dp, bottom = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                EliteLogo(Modifier.size(40.dp))
                if (open) Text("Elite TV", color = Th.text, fontSize = 17.sp, fontWeight = FontWeight.ExtraBold, maxLines = 1, softWrap = false, modifier = Modifier.padding(start = 12.dp))
            }
            for (ri in top) RailRow(ri, ri.key == active, open, req(ri.key), rowH) { pick(ri.key) }
            Spacer(Modifier.weight(1f))
            // En bas : le pays, puis sous un séparateur les réglages et Quitter.
            for (ri in bottom.filter { it.key == "country" }) RailRow(ri, false, open, req(ri.key), rowH) { pick(ri.key) }
            Box(Modifier.padding(start = 8.dp, end = 8.dp, top = 4.dp, bottom = 4.dp).fillMaxWidth().height(1.dp).background(Th.text.copy(alpha = 0.16f)))
            for (ri in bottom.filter { it.key != "country" }) RailRow(ri, false, open, req(ri.key), rowH) { pick(ri.key) }
        }
    }
}

@Composable
private fun RailRow(item: RailItem, active: Boolean, open: Boolean, req: FocusRequester, rowH: androidx.compose.ui.unit.Dp = 38.dp, onClick: () -> Unit) {
    var foc by remember { mutableStateOf(false) }
    val f = foc && !RailNav.over.value
    val solid = f && Th.solidFocus
    val col = when {
        solid -> Th.focusText
        f -> Th.sel
        else -> Th.sub
    }
    Box(Modifier.fillMaxWidth().padding(vertical = 1.dp)) {
        // Page en cours : petit trait à gauche
        // Page en cours : seulement ce petit trait (pas de fond).
        if (active && !f) Box(Modifier.align(Alignment.CenterStart).offset(x = (-14).dp).width(4.dp).height(22.dp).clip(RoundedCornerShape(2.dp)).background(Th.sel).pencil())
        Row(
            Modifier.fillMaxWidth().height(rowH).clip(RoundedCornerShape(11.dp))
                .background(if (solid) Th.focusBg else if (f) Th.selTint else Color.Transparent)
                // Même sélecteur que le reste de l'app : fin cadre verre.
                .then(if (f) Modifier.glassFrame(RoundedCornerShape(11.dp), width = 2.dp) else Modifier)
                .focusRequester(req)
                .onFocusChanged { foc = it.isFocused }
                .clickable { if (!RailNav.over.value) onClick() }
                .padding(start = 16.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(Modifier.size(22.dp).pencil(), contentAlignment = Alignment.Center) { RailGlyph(item.glyph, col) }
            if (open) Text(
                tr(item.label), color = if (solid) Th.focusText else if (f) Th.text else Th.sub,
                fontSize = 15.sp, fontWeight = if (f) FontWeight.Bold else FontWeight.Normal,
                maxLines = 1, softWrap = false, modifier = Modifier.padding(start = 14.dp)
            )
        }
    }
}

// Icônes : 0-4 comme les onglets (accueil, guide, enregistrements, multiview, replay) ; 10 recherche, 11 réglages, 12 pays.
@Composable
private fun RailGlyph(kind: Int, col: Color) {
    if (kind in 0..4) { TabGlyph(kind, col); return }
    Canvas(Modifier.size(19.dp)) {
        val w = size.width
        val sw = 1.8.dp.toPx()
        when (kind) {
            10 -> {
                drawCircle(col, w * 0.34f, Offset(w * 0.42f, w * 0.42f), style = Stroke(sw))
                drawLine(col, Offset(w * 0.68f, w * 0.68f), Offset(w * 0.94f, w * 0.94f), sw, StrokeCap.Round)
            }
            11 -> {
                val c0 = Offset(w / 2f, w / 2f)
                drawCircle(col, w * 0.29f, c0, style = Stroke(w * 0.17f))
                for (k in 0 until 8) {
                    val a = Math.PI * k / 4.0
                    val ca = Math.cos(a).toFloat(); val sa = Math.sin(a).toFloat()
                    drawLine(col, Offset(c0.x + ca * w * 0.34f, c0.y + sa * w * 0.34f), Offset(c0.x + ca * w * 0.49f, c0.y + sa * w * 0.49f), w * 0.19f, StrokeCap.Butt)
                }
            }
            15 -> {
                // Séries : écran avec une pile d'épisodes derrière
                val r = w * 0.08f
                drawRoundRect(col, Offset(w * 0.08f, w * 0.30f), androidx.compose.ui.geometry.Size(w * 0.84f, w * 0.56f), cornerR(r, r), style = Stroke(sw))
                drawLine(col, Offset(w * 0.18f, w * 0.18f), Offset(w * 0.82f, w * 0.18f), sw, StrokeCap.Round)
                drawLine(col, Offset(w * 0.28f, w * 0.07f), Offset(w * 0.72f, w * 0.07f), sw, StrokeCap.Round)
                drawPath(androidx.compose.ui.graphics.Path().apply {
                    moveTo(w * 0.42f, w * 0.46f); lineTo(w * 0.62f, w * 0.58f); lineTo(w * 0.42f, w * 0.70f); close()
                }, col)
            }
            14 -> {
                // Films : clap de cinéma
                val r = w * 0.08f
                drawRoundRect(col, Offset(w * 0.08f, w * 0.40f), androidx.compose.ui.geometry.Size(w * 0.84f, w * 0.50f), cornerR(r, r), style = Stroke(sw))
                val path = androidx.compose.ui.graphics.Path().apply {
                    moveTo(w * 0.10f, w * 0.30f); lineTo(w * 0.86f, w * 0.10f)
                }
                drawPath(path, col, style = Stroke(sw, cap = StrokeCap.Round))
                drawLine(col, Offset(w * 0.10f, w * 0.30f), Offset(w * 0.10f, w * 0.40f), sw, StrokeCap.Round)
                drawLine(col, Offset(w * 0.34f, w * 0.24f), Offset(w * 0.42f, w * 0.40f), sw, StrokeCap.Round)
                drawLine(col, Offset(w * 0.60f, w * 0.17f), Offset(w * 0.68f, w * 0.40f), sw, StrokeCap.Round)
            }
            16 -> {
                // Football : ballon classique. Pentagone plein au centre, coutures vers les pièces du bord, cercle autour.
                val c0 = Offset(w / 2f, w / 2f)
                fun pent(cx: Float, cy: Float, r: Float, rot: Double) = androidx.compose.ui.graphics.Path().apply {
                    for (k in 0 until 5) {
                        val a = rot + k * 2 * Math.PI / 5
                        val x = cx + Math.cos(a).toFloat() * r; val y = cy + Math.sin(a).toFloat() * r
                        if (k == 0) moveTo(x, y) else lineTo(x, y)
                    }
                    close()
                }
                val edge = androidx.compose.ui.graphics.Path().apply { addOval(androidx.compose.ui.geometry.Rect(c0, w * 0.46f)) }
                clipPath(edge) {
                    for (k in 0 until 5) {
                        val a = -Math.PI / 2 + k * 2 * Math.PI / 5
                        drawPath(pent(c0.x + Math.cos(a).toFloat() * w * 0.49f, c0.y + Math.sin(a).toFloat() * w * 0.49f, w * 0.17f, a + Math.PI), col)
                    }
                }
                drawPath(pent(c0.x, c0.y, w * 0.17f, -Math.PI / 2), col)
                for (k in 0 until 5) {
                    val a = -Math.PI / 2 + k * 2 * Math.PI / 5
                    val ca = Math.cos(a).toFloat(); val sa = Math.sin(a).toFloat()
                    drawLine(col, Offset(c0.x + ca * w * 0.17f, c0.y + sa * w * 0.17f), Offset(c0.x + ca * w * 0.33f, c0.y + sa * w * 0.33f), sw * 0.75f, StrokeCap.Round)
                }
                drawCircle(col, w * 0.46f, c0, style = Stroke(sw))
            }
            13 -> {
                // Quitter : symbole marche / arrêt
                drawArc(col, -60f, 300f, false, Offset(w * 0.12f, w * 0.16f), androidx.compose.ui.geometry.Size(w * 0.76f, w * 0.76f), style = Stroke(sw, cap = StrokeCap.Round))
                drawLine(col, Offset(w * 0.5f, w * 0.04f), Offset(w * 0.5f, w * 0.46f), sw, StrokeCap.Round)
            }
            else -> {
                // Globe
                val c0 = Offset(w / 2f, w / 2f)
                drawCircle(col, w * 0.45f, c0, style = Stroke(sw))
                drawOval(col, Offset(w * 0.3f, w * 0.05f), androidx.compose.ui.geometry.Size(w * 0.4f, w * 0.9f), style = Stroke(sw))
                drawLine(col, Offset(w * 0.06f, w * 0.5f), Offset(w * 0.94f, w * 0.5f), sw)
            }
        }
    }
}

