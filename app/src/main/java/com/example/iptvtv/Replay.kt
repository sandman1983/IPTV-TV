package com.example.iptvtv

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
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
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.draw.drawWithContent
import kotlinx.coroutines.launch
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream

// Écran Replay (comme l'app Arte) : logos des chaînes avec archive, puis les jours, puis les programmes du jour.
// Dernière sélection gardée (retour du lecteur au même endroit).
object ReplayState { var chId = 0; var day = 0; var progStart = 0L }

// Guide mémorisé des chaînes avec replay : le guide XML ne contient que aujourd'hui et la suite,
// on garde donc chaque jour ce qu'il contenait (titres, vignettes, textes), 8 jours au plus.
object ReplayStore {
    private const val VER = 1
    private var data: HashMap<String, List<Prog>>? = null
    private fun file(ctx: android.content.Context) = File(ctx.filesDir, "replay_epg.gz")

    @Synchronized
    private fun ensure(ctx: android.content.Context): HashMap<String, List<Prog>> {
        data?.let { return it }
        val m = HashMap<String, List<Prog>>()
        try {
            val f = file(ctx)
            if (f.exists()) DataInputStream(GZIPInputStream(f.inputStream().buffered())).use { i ->
                if (i.readInt() == VER) repeat(i.readInt()) {
                    val id = i.readUTF()
                    val l = ArrayList<Prog>()
                    repeat(i.readInt()) {
                        l.add(Prog(i.readUTF(), i.readUTF(), i.readUTF(), i.readUTF(), i.readLong(), i.readLong(), i.readUTF()))
                    }
                    m[id] = l
                }
            }
        } catch (e: Exception) { m.clear() }
        data = m
        return m
    }

    fun get(ctx: android.content.Context, epgId: String): List<Prog> = ensure(ctx)[epgId] ?: emptyList()

    @Synchronized
    fun update(ctx: android.content.Context, epg: Epg, chans: List<Channel>) {
        val m = ensure(ctx)
        val now = System.currentTimeMillis()
        val keep = now - 8 * 86400000L
        val ids = chans.map { it.epgId }.filter { it.isNotBlank() }.toHashSet()
        var changed = false
        for (id in ids) {
            val fresh = epg.progs[id] ?: continue
            val old = m[id] ?: emptyList()
            // Les nouveaux programmes remplacent les anciens à la même heure ; le reste du passé est gardé.
            val byStart = LinkedHashMap<Long, Prog>()
            for (p in old) if (p.start >= keep) byStart[p.start] = p
            for (p in fresh) if (p.start >= keep) byStart[p.start] = p
            val l = byStart.values.sortedBy { it.start }
            if (l.size != old.size || l.lastOrNull()?.start != old.lastOrNull()?.start || l.firstOrNull()?.start != old.firstOrNull()?.start) changed = true
            m[id] = l
        }
        // Chaînes qui n'ont plus de replay : on les oublie.
        if (m.keys.retainAll(ids)) changed = true
        if (!changed) return
        try {
            DataOutputStream(GZIPOutputStream(file(ctx).outputStream().buffered())).use { o ->
                o.writeInt(VER)
                o.writeInt(m.size)
                for ((id, l) in m) {
                    o.writeUTF(id); o.writeInt(l.size)
                    for (p in l) {
                        o.writeUTF(p.title); o.writeUTF(p.sub); o.writeUTF(p.cat); o.writeUTF(p.icon)
                        o.writeLong(p.start); o.writeLong(p.stop); o.writeUTF(p.desc.take(1500))
                    }
                }
            }
        } catch (e: Exception) { }
    }
}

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

// Taille des lignes : 5 lignes entières, avec un bout de ligne en haut et en bas.
private val R_ROW = 80.dp
private val R_GAP = 4.dp
private val R_PEEK = 26.dp

// Un programme de la liste : rejouable ou non.
private class RItem(val p: Prog, val replay: Boolean, val raw: Boolean = false)

private fun dayStart(t: Long): Long {
    val c = Calendar.getInstance()
    c.timeInMillis = t
    c.set(Calendar.HOUR_OF_DAY, 0); c.set(Calendar.MINUTE, 0); c.set(Calendar.SECOND, 0); c.set(Calendar.MILLISECOND, 0)
    return c.timeInMillis
}

// Programmes d'une chaîne : uniquement VOTRE guide (mémorisé + actuel), avec ses vignettes et épisodes.
// La liste du fournisseur ne sert qu'à savoir jusqu'où remonte l'archive (certaines chaînes : quelques heures)
// et à remplir un jour que votre guide ne couvre pas du tout.
private fun buildItems(c: Channel, xml: List<Prog>, api: List<Prog>?, now: Long): List<RItem> {
    val lo = dayStart(now) - c.arch.coerceIn(1, 7) * 86400000L
    val hi = dayStart(now) + 86400000L
    // Une seule entrée par heure de début, de préférence avec vignette puis avec la plus longue description.
    val byStart = HashMap<Long, Prog>()
    for (p in xml) {
        if (p.start < lo || p.start >= hi) continue
        val ex = byStart[p.start]
        if (ex == null || (ex.icon.isBlank() && p.icon.isNotBlank()) || (ex.icon.isNotBlank() == p.icon.isNotBlank() && p.desc.length > ex.desc.length)) byStart[p.start] = p
    }
    val guide = byStart.values.sortedBy { it.start }
    val arc = api.orEmpty().filter { it.start >= lo && it.stop <= now }
    // Début réel de l'archive selon le fournisseur (sinon : la durée annoncée pour la chaîne).
    val archFrom = arc.minOfOrNull { it.start }
    fun playable(p: Prog): Boolean =
        if (archFrom != null) p.stop <= now && p.start >= archFrom - 5 * 60000L && Catchup.liveOk(c)
        else Catchup.can(c, p, now)
    val out = ArrayList<RItem>()
    for (p in guide) out.add(RItem(p, playable(p)))
    // Jour sans aucun programme dans votre guide : la liste du fournisseur (titres seulement) le remplit.
    val covered = guide.map { dayStart(it.start) }.toHashSet()
    val fill = ArrayList<Prog>()
    for (a in arc.sortedBy { it.start }) {
        if (dayStart(a.start) in covered) continue
        // Doublons du fournisseur (même heure, ou même titre à 15 min près) : un seul.
        val ka = mkey(a.title)
        if (fill.any { b -> b.start == a.start || (Math.abs(b.start - a.start) <= 15 * 60000L && ka.isNotEmpty() && mkey(b.title).let { kb -> kb == ka || kb.startsWith(ka) || ka.startsWith(kb) }) }) continue
        fill.add(a)
    }
    for (a in fill) out.add(RItem(a, true, raw = true))
    return out.sortedBy { it.p.start }
}

@Composable
fun ReplayScreen(
    chans: List<Channel>, epg: Epg, onLive: (Channel) -> Unit, onPlay: (Channel, Prog) -> Unit,
    countryName: String = "", onCountry: () -> Unit = {}, onBack: () -> Unit
) {
    val ctx = LocalContext.current
    val list = remember(chans) { chans.filter { Catchup.liveOk(it) } }
    var selId by remember { mutableStateOf(list.firstOrNull { it.id == ReplayState.chId }?.id ?: list.firstOrNull()?.id ?: 0) }
    // Autre pays : la chaîne choisie n'est plus dans la liste, on prend la première.
    if (list.isNotEmpty() && list.none { it.id == selId }) selId = list.first().id
    val sel = list.firstOrNull { it.id == selId }
    val maxDays = (sel?.arch ?: 1).coerceIn(1, 7)
    var day by remember { mutableStateOf(ReplayState.day) }
    if (day > maxDays) day = maxDays
    var nowMs by remember { mutableStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) { while (true) { delay(30000); nowMs = System.currentTimeMillis() } }
    val today = remember { dayStart(System.currentTimeMillis()) }
    val chReqs = remember(list) { List(list.size) { FocusRequester() } }
    val dayReqs = remember { List(8) { FocusRequester() } }
    var progFocus by remember { mutableStateOf(false) }
    val chState = rememberLazyListState(initialFirstVisibleItemIndex = (list.indexOfFirst { it.id == selId } - 2).coerceAtLeast(0))
    val progState = rememberLazyListState()

    var api by remember { mutableStateOf<List<Prog>?>(null) }
    var loading by remember { mutableStateOf(false) }
    LaunchedEffect(selId) {
        api = null
        val c = sel ?: return@LaunchedEffect
        delay(350) // on attend que la sélection se pose (défilement rapide des logos)
        loading = true
        api = ReplayData.load(c)
        loading = false
    }
    val items = remember(api, selId, epg) {
        val c = sel
        if (c == null) emptyList() else {
            val xml = ReplayStore.get(ctx, c.epgId) + (epg.progs[c.epgId] ?: emptyList())
            buildItems(c, xml, api, System.currentTimeMillis())
        }
    }
    // Jour 0 = aujourd'hui, 1 = hier…
    val dayStartMs = today - day * 86400000L
    val shown = remember(items, day) { items.filter { it.p.start >= dayStartMs && it.p.start < dayStartMs + 86400000L } }
    val rowReqs = remember(shown) { List(shown.size) { FocusRequester() } }
    // Programme sur lequel on arrive depuis les jours : le direct (aujourd'hui) ou le premier du jour.
    fun entryIdx(): Int = if (day == 0) shown.indexOfFirst { it.p.start <= nowMs && nowMs < it.p.stop }
        .let { i -> if (i < 0) shown.indexOfLast { it.p.stop <= nowMs }.coerceAtLeast(0) else i } else 0
    val scope = rememberCoroutineScope()
    val dens = androidx.compose.ui.platform.LocalDensity.current
    // Ligne sélectionnée vers le haut de la liste, avec un bout de la ligne précédente visible (fondu).
    suspend fun placeRow(i: Int, anim: Boolean) {
        val step = with(dens) { (R_ROW + R_GAP).toPx() }
        val peek = with(dens) { R_PEEK.toPx() }
        val idx = (i - 2).coerceAtLeast(0)
        try {
            if (idx == 0) { if (anim) progState.animateScrollToItem(0) else progState.scrollToItem(0) }
            else if (anim) progState.animateScrollToItem(idx - 1, (step - peek).toInt())
            else progState.scrollToItem(idx - 1, (step - peek).toInt())
        } catch (e: Exception) { if (e is kotlinx.coroutines.CancellationException) throw e }
    }
    fun focusDay() { try { dayReqs[day].requestFocus() } catch (e: Exception) { } }
    fun focusCh() { try { chReqs.getOrNull(list.indexOfFirst { it.id == selId })?.requestFocus() } catch (e: Exception) { } }
    fun keyNav(ev: androidx.compose.ui.input.key.KeyEvent, right: (() -> Unit)?, left: (() -> Unit)?): Boolean {
        if (ev.type != androidx.compose.ui.input.key.KeyEventType.KeyDown) return false
        if (ev.key == androidx.compose.ui.input.key.Key.DirectionRight && right != null) { right(); return true }
        if (ev.key == androidx.compose.ui.input.key.Key.DirectionLeft && left != null) { left(); return true }
        return false
    }

    // Ouverture de la liste : aujourd'hui sur le direct, sinon au début du jour ; retour du lecteur : sur le programme lancé.
    var restore by remember { mutableStateOf(ReplayState.progStart) }
    LaunchedEffect(shown) {
        if (shown.isEmpty()) return@LaunchedEffect
        val r = restore
        val ri = if (r != 0L) shown.indexOfFirst { it.p.start == r } else -1
        val target = when {
            ri >= 0 -> ri
            else -> entryIdx()
        }
        placeRow(target, false)
        if (ri >= 0) {
            delay(150)
            try { rowReqs[ri].requestFocus() } catch (e: Exception) { }
            restore = 0L
        } else if (r != 0L && api != null) restore = 0L
    }
    LaunchedEffect(Unit) {
        if (ReplayState.progStart == 0L) {
            delay(300)
            try { chReqs.getOrNull(list.indexOfFirst { it.id == selId })?.requestFocus() } catch (e: Exception) { }
        }
    }
    BackHandler {
        if (progFocus) focusDay() else onBack()
    }

    // Fond transparent comme le guide : le direct se devine derrière un voile dégradé.
    Box(
        Modifier.fillMaxSize()
            .background(Brush.verticalGradient(0f to Color(0xB3000000), 0.4f to Color(0x99000000), 1f to Color(0xE0000000)))
            .background(Brush.horizontalGradient(0f to Color(0x99000000), 0.3f to Color(0x55000000), 0.7f to Color(0x66000000), 1f to Color(0xB3000000)))
    ) {
        Column(Modifier.fillMaxSize()) {
            Row(
                Modifier.fillMaxWidth().background(Th.headerP).padding(horizontal = 24.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                EliteLogo(Modifier.padding(end = 28.dp).size(44.dp))
                TopTab("Replay", true, icon = 4) { }
                if (countryName.isNotBlank()) {
                    Spacer(Modifier.width(14.dp))
                    Box(Modifier.width(1.dp).height(22.dp).background(Th.divider))
                    Spacer(Modifier.width(6.dp))
                    TopTab(countryName, false) { onCountry() }
                }
                if (sel != null) {
                    Spacer(Modifier.width(14.dp))
                    Box(Modifier.width(1.dp).height(22.dp).background(Th.divider))
                    Spacer(Modifier.width(16.dp))
                    Text(niceName(sel.name), color = Th.text, fontSize = 16.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                    Text("   ·   ${sel.arch} day" + (if (sel.arch > 1) "s" else "") + " of replay", color = Th.sub, fontSize = 13.sp, maxLines = 1)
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
            Row(Modifier.fillMaxSize()) {
                // 1. Logos des chaînes avec replay
                LazyColumn(
                    state = chState,
                    modifier = Modifier.width(112.dp).fillMaxHeight().background(Color(0x33000000))
                        .onPreviewKeyEvent { keyNav(it, { focusDay() }, null) },
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 12.dp)
                ) {
                    itemsIndexed(list, key = { _, c -> c.id }) { i, c ->
                        RLogo(c, c.id == selId, chReqs[i]) {
                            if (selId != c.id) { selId = c.id; ReplayState.chId = c.id; ReplayState.progStart = 0L; restore = 0L }
                        }
                    }
                }
                // 2. Jours, du plus ancien à aujourd'hui (comme Arte)
                LazyColumn(
                    modifier = Modifier.width(270.dp).fillMaxHeight().background(Th.cell.copy(alpha = 0.45f))
                        .onPreviewKeyEvent {
                            keyNav(it, {
                                val i = entryIdx()
                                if (shown.isNotEmpty()) try { rowReqs[i].requestFocus() } catch (e: Exception) {
                                    try { rowReqs[(progState.firstVisibleItemIndex + 1).coerceAtMost(shown.size - 1)].requestFocus() } catch (e2: Exception) { }
                                }
                            }, { focusCh() })
                        },
                    contentPadding = PaddingValues(vertical = 14.dp),
                    reverseLayout = false
                ) {
                    val days = (maxDays downTo 0).toList()
                    itemsIndexed(days, key = { _, d -> d }) { _, d ->
                        val t = today - d * 86400000L
                        val label = when (d) {
                            0 -> "Today"
                            1 -> "Yesterday"
                            else -> SimpleDateFormat("EEEE", Locale.ENGLISH).format(Date(t))
                        }
                        RDay(label, SimpleDateFormat("d MMM", Locale.ENGLISH).format(Date(t)), day == d, dayReqs[d]) {
                            if (day != d) { day = d; ReplayState.day = d; ReplayState.progStart = 0L; restore = 0L }
                        }
                    }
                }
                // 3. Programmes du jour
                Box(Modifier.weight(1f).fillMaxHeight().onFocusChanged { progFocus = it.hasFocus }.onPreviewKeyEvent { keyNav(it, null, { focusDay() }) }) {
                    if (shown.isEmpty()) {
                        Text(
                            if (loading || api == null) "Loading…" else "No programme saved for this day.",
                            color = Th.sub, fontSize = 16.sp, modifier = Modifier.align(Alignment.Center)
                        )
                    } else {
                        LazyColumn(
                            state = progState,
                            // Haut et bas de la liste en fondu (les lignes coupées s'effacent)
                            modifier = Modifier.fillMaxSize()
                                .graphicsLayer { compositingStrategy = androidx.compose.ui.graphics.CompositingStrategy.Offscreen }
                                .drawWithContent {
                                    drawContent()
                                    val fh = R_PEEK.toPx() + 10.dp.toPx()
                                    drawRect(Brush.verticalGradient(listOf(Color.Transparent, Color.Black), startY = 0f, endY = fh), blendMode = androidx.compose.ui.graphics.BlendMode.DstIn)
                                    drawRect(Brush.verticalGradient(listOf(Color.Black, Color.Transparent), startY = size.height - fh, endY = size.height), blendMode = androidx.compose.ui.graphics.BlendMode.DstIn)
                                },
                            contentPadding = PaddingValues(start = 24.dp, end = 36.dp, top = R_PEEK, bottom = 200.dp),
                            verticalArrangement = Arrangement.spacedBy(R_GAP)
                        ) {
                            itemsIndexed(shown, key = { i, ri -> "${ri.p.start}_$i" }) { i, ri ->
                                val c = sel!!
                                val p = ri.p
                                val live = p.start <= nowMs && nowMs < p.stop
                                val w = remember(p.start) { Watch.get(ctx, "cu_${c.id}_${p.start}") }
                                RRow(c, p, ri.replay, live, p.start > nowMs, w, rowReqs[i], { scope.launch { placeRow(i, true) } }) {
                                    if (ri.replay) {
                                        ReplayState.chId = c.id; ReplayState.day = day; ReplayState.progStart = p.start
                                        onPlay(c, p)
                                    } else if (live) onLive(c)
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
private fun RLogo(c: Channel, selected: Boolean, req: FocusRequester, onFocus: () -> Unit) {
    var f by remember { mutableStateOf(false) }
    Box(
        Modifier.fillMaxWidth().padding(vertical = 5.dp).height(54.dp).clip(RoundedCornerShape(10.dp))
            .background(if (f && Th.solidFocus) Th.focusBg else if (selected) Th.selTint else Color.Transparent)
            .then(if (f) Modifier.border(2.dp, Th.sel, RoundedCornerShape(10.dp)) else if (selected) Modifier.border(1.dp, Th.sel.copy(alpha = 0.5f), RoundedCornerShape(10.dp)) else Modifier)
            .focusRequester(req)
            .onFocusChanged { f = it.isFocused; if (it.isFocused) onFocus() }
            .clickable { onFocus() }
            .padding(8.dp),
        contentAlignment = Alignment.Center
    ) {
        if (c.icon.isNotBlank()) {
            AsyncImage(
                model = c.icon, contentDescription = null, colorFilter = invFilter(c.invert),
                modifier = Modifier.fillMaxSize(), contentScale = ContentScale.Fit
            )
        } else {
            Text(niceName(c.name), color = Th.text, fontSize = 11.sp, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
private fun RDay(label: String, date: String, selected: Boolean, req: FocusRequester, onFocus: () -> Unit) {
    var f by remember { mutableStateOf(false) }
    val solid = f && Th.solidFocus
    Row(
        Modifier.fillMaxWidth().height(52.dp)
            .background(if (solid) Th.focusBg else if (selected) Color(0x26FFFFFF) else Color.Transparent)
            .then(if (f) Modifier.border(2.dp, Th.sel) else Modifier)
            .focusRequester(req)
            .onFocusChanged { f = it.isFocused; if (it.isFocused) onFocus() }
            .clickable { onFocus() }
            .padding(horizontal = 26.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(label, color = if (solid) Th.focusText else if (selected || f) Th.text else Th.sub, fontSize = 16.sp, fontWeight = FontWeight.Bold)
        Text("  $date", color = if (solid) Th.focusSub else Th.sub, fontSize = 15.sp)
    }
}

@Composable
private fun RRow(c: Channel, p: Prog, replay: Boolean, live: Boolean, future: Boolean, w: Triple<Long, Long, Long>?, req: FocusRequester, onFocused: () -> Unit, onClick: () -> Unit) {
    var f by remember { mutableStateOf(false) }
    val solid = f && Th.solidFocus
    val dim = !replay && !live
    Row(
        Modifier.fillMaxWidth().height(R_ROW).clip(RoundedCornerShape(10.dp))
            .background(if (solid) Th.focusBg else if (f) Color(0x2EFFFFFF) else Color.Transparent)
            .then(if (f && !solid) Modifier.glassEdge(RoundedCornerShape(10.dp)) else Modifier)
            .focusRequester(req)
            .onFocusChanged { f = it.isFocused; if (it.isFocused) onFocused() }
            .clickable { onClick() }
            .padding(horizontal = 10.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        // Vignette 16:9 (guide), sinon fond du thème avec le logo
        Box(
            Modifier.fillMaxHeight().aspectRatio(16f / 9f).clip(RoundedCornerShape(6.dp))
                .then(if (live) Modifier.border(2.dp, Color(0xFFE5484D), RoundedCornerShape(6.dp)) else Modifier)
        ) {
            if (p.icon.isNotBlank()) {
                AsyncImage(model = p.icon, contentDescription = null, modifier = Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
            } else {
                ArtBg()
                if (c.icon.isNotBlank()) {
                    AsyncImage(
                        model = c.icon, contentDescription = null, colorFilter = invFilter(c.invert),
                        modifier = Modifier.align(Alignment.Center).fillMaxSize(0.42f), contentScale = ContentScale.Fit
                    )
                }
            }
            if (dim) Box(Modifier.fillMaxSize().background(Color(0x80000000)))
            if (live) {
                Row(
                    Modifier.align(Alignment.TopStart).padding(6.dp).clip(RoundedCornerShape(4.dp))
                        .background(Color(0xE6FFFFFF)).padding(horizontal = 6.dp, vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(Modifier.size(6.dp).clip(androidx.compose.foundation.shape.CircleShape).background(Color(0xFFE5484D)))
                    Text(" LIVE", color = Color(0xFF111111), fontSize = 10.sp, fontWeight = FontWeight.Bold)
                }
            }
            // Déjà commencé : barre de progression
            if (replay && w != null && w.second > 0L && w.first > 0L) {
                Box(Modifier.align(Alignment.BottomStart).fillMaxWidth().height(4.dp).background(Color(0x66000000))) {
                    Box(Modifier.fillMaxHeight().fillMaxWidth((w.first.toFloat() / w.second).coerceIn(0f, 1f)).background(Th.sel))
                }
            }
        }
        Spacer(Modifier.width(18.dp))
        Column(Modifier.weight(1f)) {
            val tc = if (solid) Th.focusText else if (dim) Th.sub else Th.text
            val sc = if (solid) Th.focusSub else Th.sub
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(hm(p.start), color = tc, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                if (replay) {
                    Spacer(Modifier.width(8.dp))
                    // Petit triangle "lecture"
                    androidx.compose.foundation.Canvas(Modifier.size(9.dp)) {
                        drawPath(androidx.compose.ui.graphics.Path().apply {
                            moveTo(size.width * 0.15f, 0f); lineTo(size.width, size.height / 2f); lineTo(size.width * 0.15f, size.height); close()
                        }, tc)
                    }
                }
                if (future) Text("   later today", color = sc, fontSize = 12.sp)
            }
            Text(
                p.title.ifBlank { niceName(c.name) }, color = tc, fontSize = 15.sp, fontWeight = FontWeight.Bold,
                maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 1.dp)
            )
            val line = p.sub.ifBlank { p.cat }
            if (line.isNotBlank()) {
                Text(line, color = sc, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 1.dp))
            }
        }
    }
}
