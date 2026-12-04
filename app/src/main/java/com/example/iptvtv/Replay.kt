package com.example.iptvtv

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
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
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import coil.compose.AsyncImage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

// Écran Replay : toutes les chaînes avec archive, les jours en onglets, les programmes en cartes avec vignette.
// Dernière sélection gardée (retour du lecteur au même endroit).
object ReplayState { var chId = 0; var day = 0; var progStart = 0L }

// Liste des programmes archivés donnée par le fournisseur (Xtream), gardée en mémoire 10 min par chaîne.
private object ReplayData {
    val cache = HashMap<Int, Pair<Long, List<Prog>>>()
    private val RX = Regex("^(.*)/live/([^/]+)/([^/]+)/(\\d+)\\.[A-Za-z0-9]+$")

    private fun b64(s: String): String = try {
        String(android.util.Base64.decode(s, android.util.Base64.DEFAULT), Charsets.UTF_8)
    } catch (e: Exception) { s }

    suspend fun load(ch: Channel): List<Prog> = withContext(Dispatchers.IO) {
        val c = cache[ch.id]
        if (c != null && System.currentTimeMillis() - c.first < 10 * 60000L) return@withContext c.second
        val m = RX.find(ch.url) ?: return@withContext emptyList()
        val host = m.groupValues[1]; val u = m.groupValues[2]; val pw = m.groupValues[3]; val id = m.groupValues[4]
        val out = ArrayList<Prog>()
        try {
            val txt = openUrl("$host/player_api.php?username=$u&password=$pw&action=get_simple_data_table&stream_id=$id")
                .bufferedReader().use { it.readText() }
            val arr = org.json.JSONObject(txt).optJSONArray("epg_listings")
            if (arr != null) for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                // Seulement ce que le fournisseur a vraiment archivé (si l'information est donnée).
                if (o.has("has_archive") && o.optString("has_archive") != "1") continue
                val st = o.optString("start_timestamp").toLongOrNull() ?: continue
                val sp = o.optString("stop_timestamp").toLongOrNull() ?: continue
                out.add(Prog(b64(o.optString("title")).trim(), "", "", "", st * 1000L, sp * 1000L, b64(o.optString("description")).trim()))
            }
        } catch (e: Exception) { }
        cache[ch.id] = Pair(System.currentTimeMillis(), out)
        out
    }
}

private fun dayStart(t: Long): Long {
    val c = Calendar.getInstance()
    c.timeInMillis = t
    c.set(Calendar.HOUR_OF_DAY, 0); c.set(Calendar.MINUTE, 0); c.set(Calendar.SECOND, 0); c.set(Calendar.MILLISECOND, 0)
    return c.timeInMillis
}

@Composable
fun ReplayScreen(chans: List<Channel>, epg: Epg, onPlay: (Channel, Prog) -> Unit, onBack: () -> Unit) {
    val ctx = LocalContext.current
    val list = remember(chans) { chans.filter { Catchup.liveOk(it) } }
    var selId by remember { mutableStateOf(list.firstOrNull { it.id == ReplayState.chId }?.id ?: list.firstOrNull()?.id ?: 0) }
    val sel = list.firstOrNull { it.id == selId }
    val maxDays = (sel?.arch ?: 1).coerceIn(1, 7)
    var day by remember { mutableStateOf(ReplayState.day) }
    if (day >= maxDays) day = maxDays - 1
    var gridFocus by remember { mutableStateOf(false) }
    val chReqs = remember(list) { List(list.size) { FocusRequester() } }
    val listState = rememberLazyListState(initialFirstVisibleItemIndex = (list.indexOfFirst { it.id == selId } - 2).coerceAtLeast(0))
    val gridState = rememberLazyGridState()
    val today = remember { dayStart(System.currentTimeMillis()) }

    // Programmes de la chaîne : liste du fournisseur, complétée par le guide XML (vignette, description, épisode).
    var api by remember { mutableStateOf<List<Prog>?>(null) }
    var loading by remember { mutableStateOf(false) }
    LaunchedEffect(selId) {
        api = null
        val c = sel ?: return@LaunchedEffect
        delay(350) // on attend que la sélection se pose (défilement rapide dans la liste)
        loading = true
        api = ReplayData.load(c)
        loading = false
    }
    val progs = remember(api, selId, epg) {
        val c = sel
        if (c == null) emptyList() else {
            val now = System.currentTimeMillis()
            val xml = epg.progs[c.epgId] ?: emptyList()
            val base = api.orEmpty()
            val merged = if (base.isNotEmpty()) base.map { a ->
                // Même programme dans le guide XML (début à 10 min près) : on prend ses textes et son image.
                val x = xml.minByOrNull { Math.abs(it.start - a.start) }?.takeIf { Math.abs(it.start - a.start) <= 10 * 60000L }
                if (x != null) x.copy(start = a.start, stop = a.stop) else a
            } else xml
            // Le fournisseur peut donner deux fois le même programme : un seul par heure de début.
            merged.filter { it.stop <= now && it.start >= now - c.arch * 86400000L }
                .groupBy { it.start }.values.map { g -> g.maxWithOrNull(compareBy<Prog>({ it.icon.isNotBlank() }, { it.desc.length })) ?: g[0] }
        }
    }
    val dayStartMs = today - day * 86400000L
    val shown = remember(progs, day) { progs.filter { it.start >= dayStartMs && it.start < dayStartMs + 86400000L }.sortedByDescending { it.start } }
    val cardReqs = remember(shown) { List(shown.size) { FocusRequester() } }

    // Retour du lecteur : la sélection revient sur la carte lancée.
    var restore by remember { mutableStateOf(ReplayState.progStart) }
    LaunchedEffect(shown) {
        val r = restore
        if (r != 0L) {
            val i = shown.indexOfFirst { it.start == r }
            if (i >= 0) {
                try { gridState.scrollToItem(i) } catch (e: Exception) { if (e is kotlinx.coroutines.CancellationException) throw e }
                delay(150)
                try { cardReqs[i].requestFocus() } catch (e: Exception) { }
                restore = 0L
            } else if (api != null) restore = 0L
        }
    }
    LaunchedEffect(Unit) {
        if (ReplayState.progStart == 0L) {
            delay(300)
            val i = list.indexOfFirst { it.id == selId }
            try { chReqs.getOrNull(i)?.requestFocus() } catch (e: Exception) { }
        }
    }
    BackHandler {
        if (gridFocus) {
            val i = list.indexOfFirst { it.id == selId }
            try { chReqs.getOrNull(i)?.requestFocus() } catch (e: Exception) { }
        } else onBack()
    }

    Box(Modifier.fillMaxSize().background(if (Th.light) Color(0xFFF2F2F2) else Color.Black).background(Brush.verticalGradient(0f to Th.header, 0.25f to Th.bgMid, 1f to Th.bgMid))) {
        Column(Modifier.fillMaxSize()) {
            // En-tête : logo, onglet Replay, jours
            Row(
                Modifier.fillMaxWidth().background(Th.header).padding(horizontal = 24.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                EliteLogo(Modifier.padding(end = 28.dp).size(44.dp))
                TopTab("Replay", true, icon = 4) { }
                Spacer(Modifier.width(14.dp))
                Box(Modifier.width(1.dp).height(22.dp).background(Th.divider))
                Spacer(Modifier.width(10.dp))
                for (d in 0 until maxDays) {
                    val label = when (d) {
                        0 -> "Today"
                        1 -> "Yesterday"
                        else -> SimpleDateFormat("EEE d", Locale.ENGLISH).format(Date(today - d * 86400000L))
                    }
                    TopTab(label, day == d, hPad = 10.dp) { day = d; ReplayState.day = d }
                }
                Spacer(Modifier.weight(1f))
                HeaderClock()
            }
            if (list.isEmpty()) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text("None of your channels offer replay.", color = Th.sub, fontSize = 18.sp)
                }
                return@Column
            }
            Row(Modifier.fillMaxSize().padding(top = 10.dp)) {
                // Chaînes avec replay
                LazyColumn(
                    state = listState,
                    modifier = Modifier.width(300.dp).fillMaxHeight(),
                    contentPadding = PaddingValues(start = 20.dp, end = 8.dp, top = 6.dp, bottom = 30.dp)
                ) {
                    itemsIndexed(list, key = { _, c -> c.id }) { i, c ->
                        ReplayChanRow(c, c.id == selId, chReqs[i]) {
                            if (selId != c.id) { selId = c.id; ReplayState.chId = c.id; ReplayState.progStart = 0L }
                        }
                    }
                }
                // Programmes du jour, du plus récent au plus ancien
                Box(Modifier.weight(1f).fillMaxHeight().onFocusChanged { gridFocus = it.hasFocus }) {
                    if (shown.isEmpty()) {
                        Text(
                            if (loading || api == null) "Loading…" else "No replay for this day.",
                            color = Th.sub, fontSize = 16.sp, modifier = Modifier.align(Alignment.Center)
                        )
                    } else {
                        LazyVerticalGrid(
                            columns = GridCells.Fixed(4),
                            state = gridState,
                            modifier = Modifier.fillMaxSize(),
                            contentPadding = PaddingValues(start = 12.dp, end = 28.dp, top = 6.dp, bottom = 40.dp),
                            horizontalArrangement = Arrangement.spacedBy(16.dp),
                            verticalArrangement = Arrangement.spacedBy(18.dp)
                        ) {
                            itemsIndexed(shown, key = { i, p -> "${p.start}_$i" }) { i, p ->
                                val c = sel!!
                                val w = remember(p.start) { Watch.get(ctx, "cu_${c.id}_${p.start}") }
                                ReplayCard(c, p, w, cardReqs[i]) {
                                    ReplayState.chId = c.id; ReplayState.day = day; ReplayState.progStart = p.start
                                    onPlay(c, p)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ReplayChanRow(c: Channel, selected: Boolean, req: FocusRequester, onFocus: () -> Unit) {
    var f by remember { mutableStateOf(false) }
    val solid = f && Th.solidFocus
    Row(
        Modifier.fillMaxWidth().padding(vertical = 3.dp).clip(RoundedCornerShape(9.dp))
            .background(if (solid) Th.focusBg else if (selected) Th.selTint else Th.cell.copy(alpha = 0.6f))
            .glassEdge(RoundedCornerShape(9.dp), if (f) 1f else 0f)
            .then(if (f) Modifier.border(2.dp, Th.sel, RoundedCornerShape(9.dp)) else Modifier)
            .focusRequester(req)
            .onFocusChanged { f = it.isFocused; if (it.isFocused) onFocus() }
            .clickable { onFocus() }
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(Modifier.size(56.dp, 34.dp), contentAlignment = Alignment.Center) {
            if (c.icon.isNotBlank()) {
                AsyncImage(
                    model = c.icon, contentDescription = null, colorFilter = invFilter(c.invert),
                    modifier = Modifier.fillMaxSize(), contentScale = ContentScale.Fit
                )
            }
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(
                niceName(c.name), color = if (solid) Th.focusText else if (f || selected) Th.sel else Th.text,
                fontSize = 15.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis
            )
            Text(
                "${c.arch} day" + (if (c.arch > 1) "s" else ""),
                color = if (solid) Th.focusSub else Th.sub, fontSize = 12.sp, maxLines = 1
            )
        }
    }
}

@Composable
private fun ReplayCard(c: Channel, p: Prog, w: Triple<Long, Long, Long>?, req: FocusRequester, onClick: () -> Unit) {
    var f by remember { mutableStateOf(false) }
    val sc by androidx.compose.animation.core.animateFloatAsState(if (f) 1.06f else 1f, label = "rc")
    val solid = f && Th.solidFocus
    Column(
        Modifier.zIndex(if (f) 1f else 0f).graphicsLayer { scaleX = sc; scaleY = sc }
            .clip(RoundedCornerShape(10.dp))
            .background(if (solid) Th.focusBg else Th.cell.copy(alpha = 0.85f))
            .glassEdge(RoundedCornerShape(10.dp), if (f) 1f else 0f)
            .then(if (f) Modifier.border(2.dp, Th.sel, RoundedCornerShape(10.dp)) else Modifier)
            .focusRequester(req)
            .onFocusChanged { f = it.isFocused }
            .clickable { onClick() }
    ) {
        // Vignette du programme (guide), sinon fond du thème avec le logo de la chaîne
        Box(Modifier.fillMaxWidth().aspectRatio(16f / 9f)) {
            if (p.icon.isNotBlank()) {
                AsyncImage(model = p.icon, contentDescription = null, modifier = Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
            } else {
                ArtBg()
                if (c.icon.isNotBlank()) {
                    AsyncImage(
                        model = c.icon, contentDescription = null, colorFilter = invFilter(c.invert),
                        modifier = Modifier.align(Alignment.Center).fillMaxSize(0.4f), contentScale = ContentScale.Fit
                    )
                }
            }
            // Heure en haut à gauche
            Row(
                Modifier.align(Alignment.TopStart).padding(6.dp).clip(RoundedCornerShape(5.dp))
                    .background(Color(0xB3000000)).padding(horizontal = 6.dp, vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                ReplayIcon(Color.White, 10.dp, Modifier.padding(end = 4.dp))
                Text(hm(p.start), color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.Bold)
            }
            // Déjà commencé : barre de progression
            if (w != null && w.second > 0L && w.first > 0L) {
                Box(Modifier.align(Alignment.BottomStart).fillMaxWidth().height(4.dp).background(Color(0x66000000))) {
                    Box(Modifier.fillMaxHeight().fillMaxWidth((w.first.toFloat() / w.second).coerceIn(0f, 1f)).background(Th.sel))
                }
            }
        }
        Column(Modifier.padding(horizontal = 10.dp, vertical = 7.dp)) {
            Text(
                p.title.ifBlank { niceName(c.name) }, color = if (solid) Th.focusText else Th.text,
                fontSize = 14.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis
            )
            val line = p.sub.ifBlank { p.cat }.ifBlank { hm(p.start) + " - " + hm(p.stop) }
            Text(
                line, color = if (solid) Th.focusSub else Th.sub,
                fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis
            )
        }
    }
}
