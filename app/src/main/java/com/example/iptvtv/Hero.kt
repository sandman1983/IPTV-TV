package com.example.iptvtv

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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import kotlinx.coroutines.delay

// Catégorie du guide compact, gardée quand on lance une chaîne depuis ce guide.
object HeroState {
    var cat: String = ""
}

private const val H_ROWS = 5                  // chaînes visibles dans la petite grille
private const val H_SPAN = 90                 // minutes visibles (3 créneaux de 30 min)
private val H_LABEL = 96.dp                   // colonne numéro + logo
private val H_ROW = 38.dp

// Guide compact par-dessus la vidéo en cours : à gauche le titre, l'heure et la description du programme choisi ;
// en bas à droite une petite grille (5 chaînes, 1 h 30) avec numéro + logo de chaîne.
@Composable
fun HeroGuide(
    chans: List<Channel>, epg: Epg, current: Channel?, showNums: Boolean,
    recs: List<Rec>, remOn: Boolean,
    onPlay: (Channel) -> Unit, onDvr: (Channel, Prog, String) -> Unit, onEdit: (Channel) -> Unit, onEditCat: (String) -> Unit,
    editing: Boolean = false, countryName: String = "", onCountry: () -> Unit = {}, onBack: () -> Unit
) {
    DarkZone()
    var nowMs by remember { mutableStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) { while (true) { delay(30000); nowMs = System.currentTimeMillis() } }

    var cat by remember {
        mutableStateOf(HeroState.cat.takeIf { c -> c.isEmpty() || chans.any { it.cat == c && it.id == current?.id } } ?: "")
    }
    val cats = remember(chans) { chans.map { it.cat }.distinct() }
    if (cat.isNotEmpty() && cat !in cats) cat = ""
    val rows = remember(chans, cat) { if (cat.isEmpty()) chans else chans.filter { it.cat == cat } }
    val numOf = remember(chans) { chans.withIndex().associate { it.value.id to it.index + 1 } }
    val play: (Channel) -> Unit = { ch -> HeroState.cat = cat; onPlay(ch) }

    // Chaîne choisie (par son id) ; si elle disparaît (masquée), on prend sa voisine.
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

    val slot = 30 * 60000L
    var viewStart by remember { mutableStateOf((nowMs / slot) * slot) }
    val viewEnd = viewStart + H_SPAN * 60000L
    var selStart by remember { mutableStateOf(selCh?.let { progAt(it, nowMs)?.start }) }
    fun clampView(v: Long): Long = v.coerceIn(((nowMs - 3 * 3600000L) / slot) * slot, nowMs + 34 * 3600000L)
    fun showProg(p: Prog) {
        if (p.start < viewStart) viewStart = clampView((p.start / slot) * slot)
        else if (p.start >= viewEnd - 10 * 60000L) viewStart = clampView((p.start / slot) * slot)
    }
    fun anchor(): Long {
        val p = selCh?.let { ch -> progsOf(ch).firstOrNull { it.start == selStart } }
        return maxOf(p?.start ?: nowMs, viewStart + 60000L)
    }
    // Première chaîne affichée : la sélection reste vers le milieu de la petite grille.
    val top = (selIdx - 2).coerceIn(0, (rows.size - H_ROWS).coerceAtLeast(0))

    // Barre des catégories (au-dessus de la grille) : [pays] · All · catégories
    val hasCo = countryName.isNotBlank()
    val chips = remember(cats, hasCo) { (if (hasCo) listOf("#co") else emptyList()) + listOf("") + cats }
    var inHead by remember { mutableStateOf(false) }
    var chipIdx by remember { mutableStateOf(0) }
    val chipState = rememberLazyListState()
    LaunchedEffect(chipIdx, inHead) {
        if (inHead) try { chipState.animateScrollToItem((chipIdx - 1).coerceAtLeast(0)) } catch (e: Exception) { if (e is kotlinx.coroutines.CancellationException) throw e }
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

    // Programme affiché à gauche : mis à jour après une courte pause (défilement rapide plus fluide).
    val liveSel = selCh?.let { ch -> Pair(ch, progsOf(ch).firstOrNull { it.start == selStart }) }
    var shown by remember { mutableStateOf(liveSel) }
    LaunchedEffect(liveSel?.first?.id, liveSel?.second?.start) {
        if (shown?.first?.id != liveSel?.first?.id || shown?.second?.start != liveSel?.second?.start) { delay(150); shown = liveSel }
    }

    Box(
        Modifier.fillMaxSize().onPreviewKeyEvent { ev ->
            if (editing || dvrFor != null) return@onPreviewKeyEvent false
            val k = ev.key
            val down = ev.type == KeyEventType.KeyDown
            val isOk = k == Key.DirectionCenter || k == Key.Enter || k == Key.NumPadEnter
            when {
                k == Key.Back || k == Key.Escape -> {
                    // Retour : d'abord vers les catégories, puis ferme le guide (comme la grille).
                    if (ev.type == KeyEventType.KeyUp) { if (inHead) onBack() else { chipIdx = chips.indexOf(cat).coerceAtLeast(0); inHead = true } }
                    true
                }
                isOk && inHead -> {
                    val c = chips.getOrNull(chipIdx) ?: return@onPreviewKeyEvent true
                    okLong(ev, okFired, {
                        if (c == "#co") onCountry()
                        else {
                            // Une catégorie s'ouvre toujours sur sa première chaîne, au moment présent.
                            cat = c
                            val first = (if (c.isEmpty()) chans else chans.filter { it.cat == c }).firstOrNull()
                            selId = first?.id ?: Int.MIN_VALUE
                            viewStart = clampView((nowMs / slot) * slot)
                            selStart = first?.let { progAt(it, nowMs)?.start }
                            inHead = false
                        }
                    }, { if (c.isNotEmpty() && c != "#co") onEditCat(c) })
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
                    val np = if (i >= 0) l.getOrNull(i + d) else l.firstOrNull { it.stop > viewStart && it.start < viewEnd }
                    if (np != null && np.stop > nowMs - 3 * 3600000L) {
                        selStart = np.start
                        showProg(np)
                    } else if (l.isEmpty()) {
                        viewStart = clampView(viewStart + d * slot)
                    }
                    true
                }
                else -> false
            }
        }.focusRequester(rootFr).focusable()
    ) {
        // Voiles sombres : à gauche pour le texte, en bas pour la grille ; la vidéo reste visible au-dessus.
        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0f to Color.Transparent, 0.35f to Color.Transparent, 0.62f to Th.night(0x99), 1f to Th.night(0xE6))))
        Box(Modifier.fillMaxSize().background(Brush.horizontalGradient(0f to Th.night(0x99), 0.45f to Th.night(0x33), 0.7f to Color.Transparent)))

        Row(
            Modifier.align(Alignment.BottomStart).fillMaxWidth().padding(start = 36.dp, end = 28.dp, bottom = 26.dp),
            verticalAlignment = Alignment.Bottom
        ) {
            // Infos du programme choisi
            Column(Modifier.weight(0.4f).padding(end = 24.dp, bottom = 4.dp)) {
                val sc = shown?.first
                val sp = shown?.second
                if (sc != null && sc.icon.isNotBlank()) {
                    AsyncImage(
                        model = sc.icon, contentDescription = null, colorFilter = invFilter(sc.invert),
                        modifier = Modifier.padding(bottom = 10.dp).size(110.dp, 46.dp).logoPlate(), contentScale = ContentScale.Fit, alignment = Alignment.CenterStart
                    )
                }
                Text(
                    sp?.title ?: (sc?.let { niceName(it.name) } ?: ""), color = Th.w, fontSize = 26.sp, fontWeight = FontWeight.Bold,
                    maxLines = 2, overflow = TextOverflow.Ellipsis, lineHeight = 30.sp
                )
                if (sp != null) {
                    val live = sp.start <= nowMs && nowMs < sp.stop
                    val extra = if (live) "  ·  " + tr(barDur(sp.stop - nowMs) + " left") else if (sp.start > nowMs) "  ·  " + tr("in " + barDur(sp.start - nowMs)) else ""
                    Text(
                        "${dayHm(sp.start)} - ${hm(sp.stop)}$extra", color = Th.sel, fontSize = 15.sp, fontWeight = FontWeight.Medium,
                        maxLines = 1, modifier = Modifier.padding(top = 4.dp)
                    )
                    if (sp.cat.isNotBlank()) Text(sp.cat, color = Th.dark(Color(0xFFBBBBBB)), fontSize = 13.sp, maxLines = 1, modifier = Modifier.padding(top = 2.dp))
                    val ds = sp.desc.ifBlank { sp.sub }
                    if (ds.isNotBlank()) {
                        Text(
                            ds, color = Th.dark(Color(0xFFDDDDDD)), fontSize = 14.sp, lineHeight = 19.sp, maxLines = 5, overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(top = 8.dp)
                        )
                    }
                } else if (sc != null) {
                    Text(tr("No guide information"), color = Th.dark(Color(0xFFBBBBBB)), fontSize = 15.sp, modifier = Modifier.padding(top = 4.dp))
                }
            }
            // Petite grille
            BoxWithConstraints(Modifier.weight(0.6f)) {
                val gridW = maxWidth - H_LABEL
                val dpm = gridW.value / H_SPAN
                Column {
                    // Catégories
                    LazyRow(
                        state = chipState, modifier = Modifier.fillMaxWidth().padding(bottom = 6.dp),
                        horizontalArrangement = Arrangement.spacedBy(2.dp), verticalAlignment = Alignment.CenterVertically
                    ) {
                        itemsIndexed(chips) { i, c ->
                            val label = when (c) { "#co" -> countryName; "" -> tr("All"); else -> catName(c) }
                            HeroChip(label, c != "#co" && c == cat, inHead && i == chipIdx)
                        }
                    }
                    // Heures
                    Row(Modifier.fillMaxWidth().height(22.dp)) {
                        Spacer(Modifier.width(H_LABEL))
                        Box(Modifier.width(gridW).fillMaxHeight()) {
                            var t = viewStart
                            while (t < viewEnd) {
                                Text(hm(t), color = Th.w, fontSize = 14.sp, fontWeight = FontWeight.Medium,
                                    modifier = Modifier.align(Alignment.CenterStart).offset(x = ((t - viewStart) / 60000f * dpm).dp + 2.dp))
                                t += slot
                            }
                        }
                    }
                    Box {
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            for (ri in top until minOf(rows.size, top + H_ROWS)) {
                                val ch = rows[ri]
                                val isSelRow = ri == selIdx
                                Row(Modifier.fillMaxWidth().height(H_ROW), verticalAlignment = Alignment.CenterVertically) {
                                    // Numéro + logo de la chaîne
                                    Row(Modifier.width(H_LABEL).fillMaxHeight(), verticalAlignment = Alignment.CenterVertically) {
                                        if (showNums) Text(
                                            "${numOf[ch.id] ?: 0}", color = if (isSelRow && !inHead) Th.sel else Th.dark(Color(0xFFCCCCCC)), fontSize = 12.sp,
                                            fontWeight = FontWeight.Bold, modifier = Modifier.width(34.dp)
                                        )
                                        if (ch.icon.isNotBlank()) {
                                            AsyncImage(
                                                model = ch.icon, contentDescription = null, colorFilter = invFilter(ch.invert),
                                                modifier = Modifier.weight(1f).fillMaxHeight().padding(vertical = 5.dp, horizontal = 4.dp).logoPlate(),
                                                contentScale = ContentScale.Fit
                                            )
                                        } else {
                                            Text(niceName(ch.name), color = Th.dark(Color(0xFFCCCCCC)), fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                                                modifier = Modifier.weight(1f).padding(end = 4.dp))
                                        }
                                    }
                                    Box(Modifier.width(gridW).fillMaxHeight().clip(RoundedCornerShape(0.dp))) {
                                        for (p in progsOf(ch)) {
                                            if (p.stop <= viewStart || p.start >= viewEnd) continue
                                            val x = ((p.start - viewStart) / 60000f * dpm).dp
                                            val w = ((p.stop - p.start) / 60000f * dpm).dp - 4.dp
                                            if (w <= 0.dp) continue
                                            val pad = (-x).coerceAtLeast(0.dp)
                                            val isSel = isSelRow && !inHead && p.start == selStart
                                            val live = p.start <= nowMs && nowMs < p.stop
                                            val rec = "${ch.id}_${p.start}_rec" in recIds
                                            val shape = RoundedCornerShape(19.dp)
                                            Box(
                                                Modifier.offset(x = x).width(w).fillMaxHeight().clip(shape)
                                                    .background(if (isSel) Th.sel else if (live) Th.w(0x40) else Th.w(0x26))
                                                    .padding(start = 12.dp + pad, end = 8.dp),
                                                contentAlignment = Alignment.CenterStart
                                            ) {
                                                Row(verticalAlignment = Alignment.CenterVertically) {
                                                if (rec) RecMark(ch.id, p, Modifier.padding(end = 6.dp), onLight = isSel)
                                                Text(
                                                    p.title,
                                                    color = if (isSel) (if (Th.white) Color.White else Color(0xFF151515)) else Th.dark(Color(0xFFE6E6E6)), fontSize = 13.sp,
                                                    fontWeight = if (isSel) FontWeight.Bold else FontWeight.Normal, maxLines = 1, overflow = TextOverflow.Ellipsis
                                                )
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                        // Ligne "maintenant"
                        if (nowMs in viewStart until viewEnd) {
                            val nx = H_LABEL + ((nowMs - viewStart) / 60000f * dpm).dp
                            Box(Modifier.offset(x = nx).width(2.dp).height(H_ROW * H_ROWS + 16.dp).background(Th.sel))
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

@Composable
private fun HeroChip(label: String, selected: Boolean, focused: Boolean) {
    val shape = RoundedCornerShape(9.dp)
    Column(
        Modifier.clip(shape)
            .background(if (focused) Th.selTint else Color.Transparent)
            .then(if (focused) Modifier.border(2.dp, Th.sel, shape) else Modifier)
            .padding(horizontal = 10.dp, vertical = 3.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(
            label, color = if (focused || selected) Th.sel else Th.dark(Color(0xFFCCCCCC)), fontSize = 13.sp, maxLines = 1,
            fontWeight = if (selected || focused) FontWeight.Bold else FontWeight.Normal
        )
        Box(Modifier.padding(top = 2.dp).width(18.dp).height(2.dp).background(if (selected && !focused) Th.sel else Color.Transparent))
    }
}
