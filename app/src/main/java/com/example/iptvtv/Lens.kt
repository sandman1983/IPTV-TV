package com.example.iptvtv

import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import kotlinx.coroutines.delay
import java.util.Calendar

// Catégorie du guide Lens, gardée quand on lance une chaîne depuis le guide.
object LensState {
    var cat: String = ""
}

private const val L_DPM = 5f                 // dp par minute (même échelle pour toutes les chaînes)
private val L_LABEL = 118.dp                 // colonne des chaînes
private val L_GAP = 3.dp                     // espace entre les rangées
private const val L_K = 5                    // rangées affichées au-dessus / au-dessous de la loupe
private fun lensH(level: Int): Dp = when (level) { 0 -> 158.dp; 1 -> 60.dp; 2 -> 30.dp; else -> 14.dp }

// Guide "Lens" : une loupe qui glisse sur la grille des programmes.
// La chaîne choisie est agrandie (grandes cartes avec la vignette), les autres rétrécissent pas à pas.
// Ligne "NOW" dorée fixe ; ce qui est déjà passé est assombri. Largeur des cartes = durée du programme.
@Composable
fun LensGuide(
    chans: List<Channel>, epg: Epg, current: Channel?, showNums: Boolean,
    recs: List<Rec>, remOn: Boolean,
    onPlay: (Channel) -> Unit, onDvr: (Channel, Prog, String) -> Unit, onEdit: (Channel) -> Unit, onEditCat: (String) -> Unit,
    editing: Boolean = false, countryName: String = "", onCountry: () -> Unit = {}, onBack: () -> Unit
) {
    var nowMs by remember { mutableStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) { while (true) { delay(30000); nowMs = System.currentTimeMillis() } }

    var cat by remember {
        mutableStateOf(LensState.cat.takeIf { c -> c.isEmpty() || chans.any { it.cat == c && it.id == current?.id } } ?: "")
    }
    val cats = remember(chans) { chans.map { it.cat }.distinct() }
    if (cat.isNotEmpty() && cat !in cats) cat = ""
    val rows = remember(chans, cat) { if (cat.isEmpty()) chans else chans.filter { it.cat == cat } }
    val numOf = remember(chans) { chans.withIndex().associate { it.value.id to it.index + 1 } }
    val play: (Channel) -> Unit = { ch -> LensState.cat = cat; onPlay(ch) }

    // Chaîne sous la loupe (par son id) ; si elle disparaît (masquée), on prend sa voisine.
    var selId by remember { mutableStateOf(current?.id?.takeIf { id -> rows.any { it.id == id } } ?: (rows.firstOrNull()?.id ?: Int.MIN_VALUE)) }
    val prevRows = remember { arrayOf(rows) }
    var selIdx = rows.indexOfFirst { it.id == selId }
    if (selIdx < 0 && rows.isNotEmpty()) {
        val old = prevRows[0]
        val pi = old.indexOfFirst { it.id == selId }
        val ids = rows.map { it.id }.toHashSet()
        val nb = if (pi >= 0) (old.drop(pi + 1).firstOrNull { it.id in ids } ?: old.take(pi).lastOrNull { it.id in ids }) else null
        selId = nb?.id ?: rows.first().id
        selIdx = rows.indexOfFirst { it.id == selId }.coerceAtLeast(0)
    }
    if (selIdx >= 0) prevRows[0] = rows
    val selCh = rows.getOrNull(selIdx)

    fun progsOf(ch: Channel): List<Prog> = epg.progs[ch.epgId] ?: emptyList()
    fun progAt(ch: Channel, t: Long): Prog? = progsOf(ch).firstOrNull { it.start <= t && t < it.stop }

    // Fenêtre de temps affichée (début) et programme choisi (par son heure de début).
    var viewStart by remember { mutableStateOf(nowMs - 40 * 60000L) }
    var selStart by remember { mutableStateOf(selCh?.let { progAt(it, nowMs)?.start }) }
    var spanMin by remember { mutableStateOf(150) }
    fun clampView(v: Long): Long = v.coerceIn(nowMs - 3 * 3600000L, nowMs + 34 * 3600000L)
    fun showProg(p: Prog) {
        val end = viewStart + spanMin * 60000L
        if (p.start < viewStart || p.start > end - 25 * 60000L) viewStart = clampView(p.start - 20 * 60000L)
    }
    // Repère de temps pour Haut/Bas : début du programme choisi (au moins le bord gauche visible).
    fun anchor(): Long {
        val p = selCh?.let { ch -> progsOf(ch).firstOrNull { it.start == selStart } }
        return maxOf(p?.start ?: nowMs, viewStart + 60000L)
    }
    fun jump(t: Long, lead: Long) {
        viewStart = clampView(t - lead)
        selStart = selCh?.let { progAt(it, t)?.start }
    }

    // En-tête : [pays] · Now · Prime time · Tomorrow · All · catégories
    val hasCo = countryName.isNotBlank()
    val chips = remember(cats, hasCo) {
        (if (hasCo) listOf("#co") else emptyList()) + listOf("#now", "#prime", "#tom", "") + cats
    }
    var inHead by remember { mutableStateOf(false) }
    var chipIdx by remember { mutableStateOf(0) }
    val chipState = rememberLazyListState()
    LaunchedEffect(chipIdx, inHead) {
        if (inHead) try { chipState.animateScrollToItem((chipIdx - 2).coerceAtLeast(0)) } catch (e: Exception) { if (e is kotlinx.coroutines.CancellationException) throw e }
    }

    var dvrFor by remember { mutableStateOf<Pair<Channel, Prog>?>(null) }
    var toast by remember { mutableStateOf<Pair<String, String>?>(null) }
    LaunchedEffect(toast) { if (toast != null) { delay(2200); toast = null } }
    val rootFr = remember { FocusRequester() }
    LaunchedEffect(editing, dvrFor == null) {
        if (!editing && dvrFor == null) {
            delay(120)
            try { rootFr.requestFocus() } catch (e: Exception) { }
        }
    }
    val okFired = remember { booleanArrayOf(true) }
    val recIds = remember(recs) { recs.filter { it.state == "scheduled" || it.state == "recording" }.map { it.id }.toHashSet() }

    fun moveRow(d: Int) {
        if (rows.isEmpty()) return
        val t = anchor()
        val ni = (selIdx + d).coerceIn(0, rows.size - 1)
        selId = rows[ni].id
        selStart = progAt(rows[ni], t)?.start
    }

    Box(
        Modifier.fillMaxSize().background(Th.guideBgP).onPreviewKeyEvent { ev ->
            if (editing || dvrFor != null) return@onPreviewKeyEvent false
            val k = ev.key
            val down = ev.type == KeyEventType.KeyDown
            val isOk = k == Key.DirectionCenter || k == Key.Enter || k == Key.NumPadEnter
            when {
                k == Key.Back || k == Key.Escape -> {
                    // Retour : d'abord vers l'en-tête, puis ferme le guide (comme la grille).
                    if (ev.type == KeyEventType.KeyUp) { if (inHead) onBack() else { chipIdx = chips.indexOf(cat).coerceAtLeast(0); inHead = true } }
                    true
                }
                isOk && inHead -> {
                    val c = chips.getOrNull(chipIdx) ?: return@onPreviewKeyEvent true
                    okLong(ev, okFired, {
                        when (c) {
                            "#co" -> onCountry()
                            "#now" -> { jump(nowMs, 40 * 60000L); inHead = false }
                            "#prime" -> {
                                val cal = Calendar.getInstance().apply {
                                    timeInMillis = nowMs; set(Calendar.HOUR_OF_DAY, 21); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
                                }
                                if (cal.timeInMillis < nowMs - 60 * 60000L) cal.add(Calendar.DAY_OF_MONTH, 1)
                                jump(cal.timeInMillis, 30 * 60000L); inHead = false
                            }
                            "#tom" -> {
                                val cal = Calendar.getInstance().apply {
                                    timeInMillis = nowMs; add(Calendar.DAY_OF_MONTH, 1); set(Calendar.HOUR_OF_DAY, 8); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
                                }
                                jump(cal.timeInMillis, 30 * 60000L); inHead = false
                            }
                            else -> {
                                // Une catégorie s'ouvre toujours sur sa première chaîne, au moment présent.
                                cat = c
                                val first = (if (c.isEmpty()) chans else chans.filter { it.cat == c }).firstOrNull()
                                selId = first?.id ?: Int.MIN_VALUE
                                viewStart = clampView(nowMs - 40 * 60000L)
                                selStart = first?.let { progAt(it, nowMs)?.start }
                                inHead = false
                            }
                        }
                    }, { if (c.isNotEmpty() && !c.startsWith("#")) onEditCat(c) })
                }
                isOk -> {
                    val ch = selCh ?: return@onPreviewKeyEvent true
                    val p = progsOf(ch).firstOrNull { it.start == selStart }
                    okLong(ev, okFired, {
                        if (p != null && p.start > nowMs) dvrFor = Pair(ch, p) else play(ch)
                    }, { if (p != null) PicFind.forMenu = p.title; onEdit(ch) })
                }
                !down -> false
                inHead && k == Key.DirectionLeft -> { chipIdx = (chipIdx - 1).coerceAtLeast(0); true }
                inHead && k == Key.DirectionRight -> { chipIdx = (chipIdx + 1).coerceAtMost(chips.size - 1); true }
                inHead && k == Key.DirectionDown -> { inHead = false; true }
                inHead -> true
                k == Key.DirectionUp -> {
                    if (selIdx <= 0) { chipIdx = chips.indexOf(cat).coerceAtLeast(0); inHead = true } else moveRow(-1)
                    true
                }
                k == Key.DirectionDown -> { moveRow(1); true }
                k == Key.DirectionLeft || k == Key.DirectionRight -> {
                    val ch = selCh
                    val l = if (ch != null) progsOf(ch) else emptyList()
                    val i = l.indexOfFirst { it.start == selStart }
                    val d = if (k == Key.DirectionRight) 1 else -1
                    val np = if (i >= 0) l.getOrNull(i + d) else l.firstOrNull { if (d > 0) it.start >= viewStart else it.stop <= viewStart + spanMin * 60000L }
                    if (np != null && np.stop > nowMs - 3 * 3600000L) {
                        selStart = np.start
                        showProg(np)
                    } else if (l.isEmpty()) {
                        viewStart = clampView(viewStart + d * 30 * 60000L)
                    }
                    true
                }
                else -> false
            }
        }.focusRequester(rootFr).focusable()
    ) {
        Column(Modifier.fillMaxSize()) {
            // En-tête comme les autres écrans : logo, onglet, sauts rapides, catégories, heure
            Row(
                Modifier.fillMaxWidth().background(Th.headerP).padding(horizontal = 24.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                EliteLogo(Modifier.padding(end = 28.dp).size(44.dp))
                TopTab(tr("Guide"), true, icon = 1) { }
                Spacer(Modifier.width(10.dp))
                LazyRow(
                    state = chipState, modifier = Modifier.weight(1f),
                    horizontalArrangement = Arrangement.spacedBy(4.dp), contentPadding = PaddingValues(end = 30.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    itemsIndexed(chips) { i, c ->
                        if (c == "" || c == "#now") Box(Modifier.padding(horizontal = 6.dp).width(1.dp).height(22.dp).background(Th.divider))
                        val label = when (c) { "#co" -> countryName; "#now" -> tr("Now"); "#prime" -> tr("Prime time"); "#tom" -> tr("Tomorrow"); "" -> tr("All"); else -> catName(c) }
                        LensChip(label, !c.startsWith("#") && c == cat, inHead && i == chipIdx, c.startsWith("#"))
                    }
                }
                Spacer(Modifier.width(16.dp))
                HeaderClock()
            }
            BoxWithConstraints(Modifier.fillMaxWidth().weight(1f)) {
                val schedW = maxWidth - L_LABEL - 24.dp
                val span = (schedW.value / L_DPM).toInt().coerceAtLeast(30)
                if (span != spanMin) spanMin = span
                val viewEnd = viewStart + span * 60000L
                val nowX = ((nowMs - viewStart) / 60000f * L_DPM).dp
                val nowIn = nowMs in viewStart..viewEnd

                // Rangées autour de la loupe : niveau 0 (agrandie) à 3 (très fine). Hauteurs animées : effet de loupe qui glisse.
                val win = (-L_K..L_K).map { d -> d to selIdx + d }
                val heights = win.map { (d, ri) ->
                    val lvl = minOf(kotlin.math.abs(d), 3)
                    val ch = rows.getOrNull(ri)
                    key(ch?.id ?: ("pad$d")) {
                        animateDpAsState(lensH(lvl), tween(170), label = "lensRow").value
                    }
                }
                Column(Modifier.fillMaxSize()) {
                    // Échelle de temps + étiquette "NOW"
                    Row(Modifier.fillMaxWidth().height(26.dp)) {
                        Spacer(Modifier.width(L_LABEL))
                        Box(Modifier.width(schedW).fillMaxHeight().clip(RoundedCornerShape(0.dp))) {
                            val slot = 30 * 60000L
                            var t = ((viewStart + slot - 1) / slot) * slot
                            while (t < viewEnd) {
                                val x = ((t - viewStart) / 60000f * L_DPM).dp
                                Text(hm(t), color = Th.sub, fontSize = 12.sp, modifier = Modifier.align(Alignment.CenterStart).offset(x = x + 4.dp))
                                Box(Modifier.align(Alignment.BottomStart).offset(x = x).width(1.dp).height(6.dp).background(Th.divider))
                                t += slot
                            }
                            if (nowIn) {
                                Text(
                                    tr("NOW") + " ${hm(nowMs)}", color = Color(0xFF1A1A1A), fontSize = 11.sp, fontWeight = FontWeight.Bold,
                                    modifier = Modifier.align(Alignment.CenterStart).offset(x = (nowX - 34.dp).coerceAtLeast(0.dp))
                                        .clip(RoundedCornerShape(5.dp)).background(L_GOLD).padding(horizontal = 6.dp, vertical = 2.dp)
                                )
                            }
                        }
                    }
                    Row(Modifier.fillMaxSize().padding(top = 4.dp)) {
                        // Colonne des chaînes
                        Column(Modifier.width(L_LABEL).fillMaxHeight().clip(RoundedCornerShape(0.dp)), verticalArrangement = Arrangement.spacedBy(L_GAP)) {
                            win.forEachIndexed { wi, (d, ri) ->
                                val ch = rows.getOrNull(ri)
                                val h = heights[wi]
                                if (ch == null) Spacer(Modifier.height(h))
                                else LensLabel(ch, numOf[ch.id] ?: 0, showNums, minOf(kotlin.math.abs(d), 3), h)
                            }
                        }
                        // Programmes, assombrissement du passé et ligne NOW
                        Box(Modifier.width(schedW).fillMaxHeight().clip(RoundedCornerShape(0.dp))) {
                            Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(L_GAP)) {
                                win.forEachIndexed { wi, (d, ri) ->
                                    val ch = rows.getOrNull(ri)
                                    val h = heights[wi]
                                    if (ch == null) Spacer(Modifier.height(h))
                                    else Box(Modifier.fillMaxWidth().height(h)) {
                                        val lvl = minOf(kotlin.math.abs(d), 3)
                                        for (p in progsOf(ch)) {
                                            if (p.stop <= viewStart || p.start >= viewEnd) continue
                                            val x = ((p.start - viewStart) / 60000f * L_DPM).dp
                                            val w = ((p.stop - p.start) / 60000f * L_DPM).dp - 3.dp
                                            if (w <= 0.dp) continue
                                            val isSel = d == 0 && !inHead && p.start == selStart
                                            val rec = "${ch.id}_${p.start}_rec" in recIds
                                            LensCard(p, ch.icon, lvl, isSel, rec, nowMs, (-x).coerceAtLeast(0.dp), Modifier.offset(x = x).width(w).fillMaxHeight())
                                        }
                                    }
                                }
                            }
                            if (nowX > 0.dp) {
                                // Ce qui est déjà passé est assombri
                                Box(Modifier.width(nowX.coerceAtMost(schedW)).fillMaxHeight().background(Th.night(0x73)))
                            }
                            if (nowIn) {
                                // Ligne dorée avec un léger halo
                                Box(
                                    Modifier.offset(x = nowX - 7.dp).width(14.dp).fillMaxHeight()
                                        .background(Brush.horizontalGradient(listOf(Color.Transparent, L_GOLD.copy(alpha = 0.28f), Color.Transparent)))
                                )
                                Box(Modifier.offset(x = nowX - 1.dp).width(2.dp).fillMaxHeight().background(L_GOLD))
                            }
                        }
                    }
                }
            }
        }
    }

    val tt = toast
    if (tt != null) {
        androidx.compose.ui.window.Popup(alignment = Alignment.TopCenter, offset = androidx.compose.ui.unit.IntOffset(0, 240)) {
            Column(Modifier.clip(RoundedCornerShape(6.dp)).background(Th.dusk(Color(0xE6262626))).padding(horizontal = 28.dp, vertical = 16.dp)) {
                Text(tt.first, color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.Medium)
                Text(tt.second, color = Color.White, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 4.dp))
            }
        }
    }
    val dv = dvrFor
    if (dv != null) {
        val dch = dv.first
        val dp = dv.second
        val recId = "${dch.id}_${dp.start}_rec"
        val remId = "${dch.id}_${dp.start}_rem"
        val hasRec = recs.any { it.id == recId && (it.state == "scheduled" || it.state == "recording") }
        val hasRem = recs.any { it.id == remId && it.state == "scheduled" }
        PanelDialog(own(dp.title), { dvrFor = null }, actions = { PButton("Close", { dvrFor = null }) }) {
            item { PInfo(niceName(dch.name) + "  ·  " + hm(dp.start) + " - " + hm(dp.stop)) }
            item {
                PItem(
                    if (hasRec) "Cancel recording" else "Record",
                    if (hasRec) "" else "Recorded automatically at start time",
                    { onDvr(dch, dp, if (hasRec) "unrec" else "rec"); toast = Pair(tr(if (hasRec) "Removed schedule" else "Scheduled recording"), dp.title); dvrFor = null },
                    autoFocus = true
                )
            }
            item {
                val on = SeriesState.keys.contains(seriesKey(dch.id, dp.title))
                PItem(
                    if (on) "Stop series recording" else "Record series",
                    if (on) "" else "All future episodes of this title on this channel",
                    { onDvr(dch, dp, if (on) "unseries" else "series"); dvrFor = null }
                )
            }
            if (remOn) {
                item {
                    PItem(
                        if (hasRem) "Remove reminder" else "Set reminder", "A notice appears just before it starts",
                        { onDvr(dch, dp, if (hasRem) "unrem" else "rem"); dvrFor = null }
                    )
                }
            }
            item { PItem("Watch channel", "", { dvrFor = null; play(dch) }) }
        }
    }
}

private val L_GOLD: Color get() = if (Th.white || Th.sapphire) Th.sel else Color(0xFFF5B544)

@Composable
private fun LensLabel(ch: Channel, num: Int, showNums: Boolean, level: Int, h: Dp) {
    Box(Modifier.width(L_LABEL).height(h).padding(start = 16.dp, end = 8.dp), contentAlignment = Alignment.CenterStart) {
        when (level) {
            0 -> Column {
                if (showNums) Text("$num", color = Th.sel, fontSize = 22.sp, fontWeight = FontWeight.Bold)
                if (ch.icon.isNotBlank()) {
                    AsyncImage(
                        model = ch.icon, contentDescription = null, colorFilter = invFilter(ch.invert),
                        modifier = Modifier.padding(vertical = 4.dp).size(84.dp, 40.dp).logoPlate(), contentScale = ContentScale.Fit, alignment = Alignment.CenterStart
                    )
                }
                Text(niceName(ch.name), color = Th.text, fontSize = 13.sp, fontWeight = FontWeight.Medium, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
            1 -> Row(verticalAlignment = Alignment.CenterVertically) {
                if (ch.icon.isNotBlank()) {
                    AsyncImage(
                        model = ch.icon, contentDescription = null, colorFilter = invFilter(ch.invert),
                        modifier = Modifier.padding(end = 6.dp).size(36.dp, 22.dp).logoPlate(), contentScale = ContentScale.Fit
                    )
                }
                Text(niceName(ch.name), color = Th.sub, fontSize = 12.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
            2 -> Text(niceName(ch.name), color = Th.sub, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            else -> {}
        }
    }
}

@Composable
private fun LensCard(p: Prog, logo: String, level: Int, sel: Boolean, rec: Boolean, nowMs: Long, padStart: Dp, modifier: Modifier) {
    val live = p.start <= nowMs && nowMs < p.stop
    val shape = RoundedCornerShape(if (level >= 2) 4.dp else 9.dp)
    val title = (if (!rec) "" else if (live) "● " else "○ ") + p.title
    when (level) {
        0 -> {
            val ctx = LocalContext.current
            Box(
                modifier.clip(shape).background(Th.cardBg)
                    .then(if (sel) Modifier.border(2.dp, Th.sel, shape) else Modifier)
            ) {
                if (p.icon.isNotBlank()) {
                    val req = remember(p.icon) {
                        coil.request.ImageRequest.Builder(ctx).data(p.icon).size(400, 225).precision(coil.size.Precision.INEXACT).build()
                    }
                    ProgPic(req, Modifier.fillMaxSize(), crop = true) { ArtBg(logo = logo, cat = p.cat, title = p.title) }
                } else ArtBg(logo = logo, cat = p.cat, title = p.title)
                Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0f to Color.Transparent, 0.35f to Th.night(0x55), 1f to Th.night(0xE6))))
                Column(Modifier.align(Alignment.BottomStart).padding(start = 10.dp + padStart, end = 10.dp, bottom = if (live) 12.dp else 8.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        if (live) {
                            Text(
                                "LIVE", color = Color.White, fontSize = 10.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.sp,
                                modifier = Modifier.padding(end = 6.dp).clip(RoundedCornerShape(4.dp)).background(Color(0xFFE53935)).padding(horizontal = 5.dp, vertical = 1.dp)
                            )
                        }
                        Text("${hm(p.start)} - ${hm(p.stop)}", color = Color(0xFFDDDDDD), fontSize = 12.sp, maxLines = 1, softWrap = false)
                    }
                    Text(title, color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    val ds = p.desc.ifBlank { p.sub }
                    if (ds.isNotBlank()) {
                        Text(ds, color = Color(0xFFCCCCCC), fontSize = 12.sp, maxLines = 2, overflow = TextOverflow.Ellipsis, lineHeight = 15.sp)
                    }
                }
                if (live) Bar(fracOf(p, nowMs), Modifier.align(Alignment.BottomStart).fillMaxWidth(), 4.dp, true)
            }
        }
        1 -> Column(
            modifier.clip(shape).background(if (live) Th.w(0x3D) else Th.w(0x24))
                .padding(start = 8.dp + padStart, end = 6.dp, top = 6.dp),
        ) {
            Text(title, color = Th.text, fontSize = 13.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text("${hm(p.start)} - ${hm(p.stop)}", color = Th.sub, fontSize = 11.sp, maxLines = 1, softWrap = false)
        }
        2 -> Box(
            modifier.clip(shape).background(if (live) Th.w(0x33) else Th.w(0x1F)).padding(start = 6.dp + padStart, end = 4.dp),
            contentAlignment = Alignment.CenterStart
        ) {
            Text(title, color = Th.sub, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        else -> Box(modifier.clip(shape).background(if (live) Th.w(0x40) else Th.w(0x1A)))
    }
}

@Composable
private fun LensChip(label: String, selected: Boolean, focused: Boolean, jump: Boolean) {
    val shape = RoundedCornerShape(9.dp)
    Column(
        Modifier.clip(shape)
            .background(if (focused) Th.selTint else Color.Transparent)
            .then(if (focused) Modifier.border(2.dp, Th.sel, shape) else Modifier)
            .padding(horizontal = 12.dp, vertical = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(
            label, color = if (focused || selected) Th.sel else if (jump) Th.text else Th.sub, fontSize = 14.sp, maxLines = 1,
            fontWeight = if (selected || focused) FontWeight.Bold else FontWeight.Normal
        )
        Box(Modifier.padding(top = 3.dp).width(22.dp).height(2.dp).background(if (selected && !focused) Th.sel else Color.Transparent))
    }
}
