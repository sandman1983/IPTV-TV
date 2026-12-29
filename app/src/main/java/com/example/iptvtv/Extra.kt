@file:OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)

package com.example.iptvtv

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.basicMarquee
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.zIndex
import coil.compose.AsyncImage
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.ui.PlayerView
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale


// ---------------------------------------------------------------------------
// Suivi de lecture des enregistrements (reprise + étiquette NEW)
// ---------------------------------------------------------------------------
object Watch {
    private fun sp(c: android.content.Context) = c.getSharedPreferences("watch", 0)
    // Retourne (position, durée, horodatage) ou null si jamais lu
    fun get(c: android.content.Context, id: String): Triple<Long, Long, Long>? {
        val s = sp(c).getString(id, null) ?: return null
        val p = s.split("|")
        if (p.size < 3) return null
        return Triple(p[0].toLongOrNull() ?: 0L, p[1].toLongOrNull() ?: 0L, p[2].toLongOrNull() ?: 0L)
    }
    fun set(c: android.content.Context, id: String, pos: Long, dur: Long) {
        // Film (60 min ou plus) arrêté dans les 6 dernières minutes = générique : compté comme vu (comme Netflix),
        // il quitte « Continue watching ».
        val p = if (id.startsWith("vod_") && dur >= 60 * 60000L && dur - pos in 0L..(6 * 60000L)) dur else pos
        sp(c).edit().putString(id, "$p|$dur|${System.currentTimeMillis()}").apply()
    }
    fun clear(c: android.content.Context, id: String) { sp(c).edit().remove(id).apply() }
}

private val X_GOLD: Color get() = Th.sel

// « Titre (part 2) » : le titre seul, et « Part 2 · » pour la deuxième ligne (en fin de titre, il était coupé).
private val RX_PART = Regex("^(.*) \\(part (\\d+)\\)$")
private fun partOf(t: String): Pair<String, String> = RX_PART.find(t)?.let { Pair(it.groupValues[1], tr("Part ${it.groupValues[2]}") + " · ") } ?: Pair(t, "")

private fun durTxt(ms: Long): String {
    val m = (ms / 60000L).coerceAtLeast(0L)
    return if (m < 60) "$m min" else "${m / 60} h ${"%02d".format(m % 60)}"
}

private fun bytesTxt(b: Long): String =
    if (b >= 1_000_000_000L) "%.1f ".format(b / 1e9) + tr("GB") else "${b / 1_000_000L} " + tr("MB")

// Logo de chaîne, sans fond, en bas à gauche de la vignette
@Composable
private fun LogoBadge(ch: Channel?, name: String, modifier: Modifier = Modifier, logo: String = "") {
    val lg = if (ch != null && ch.icon.isNotBlank()) ch.icon else logo
    if (lg.isNotBlank()) {
        AsyncImage(
            model = lg, contentDescription = null, colorFilter = invFilter(ch?.invert == true),
            modifier = modifier.size(50.dp, 26.dp), contentScale = ContentScale.Fit, alignment = Alignment.BottomStart
        )
    } else {
        Text(
            name.take(8).uppercase(), color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.Bold, maxLines = 1,
            style = androidx.compose.ui.text.TextStyle(shadow = androidx.compose.ui.graphics.Shadow(Color.Black, androidx.compose.ui.geometry.Offset(1f, 1f), 4f)),
            modifier = modifier
        )
    }
}

@Composable
private fun Thumb(ch: Channel?, thumb: String, name: String, modifier: Modifier = Modifier) {
    Box(modifier.background(Th.cardBg), contentAlignment = Alignment.Center) {
        if (thumb.isNotBlank()) {
            ProgPic(thumb, Modifier.fillMaxSize()) { Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { Text(name, color = Th.sub, fontSize = 11.sp, maxLines = 2, textAlign = TextAlign.Center, modifier = Modifier.padding(10.dp)) } }
        } else {
            Text(name, color = Th.sub, fontSize = 11.sp, maxLines = 2, textAlign = TextAlign.Center, modifier = Modifier.padding(10.dp))
        }
    }
}

// Grande carte (Continue watching / Recorded) : cadre doré extérieur, jamais sur la barre de progression.
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
private fun RecCard(
    w: androidx.compose.ui.unit.Dp, ch: Channel?, r: Rec, thumb: String,
    topRight: String, tagKind: Int, bottomRight: String, frac: Float?,
    line1: String, line2: androidx.compose.ui.text.AnnotatedString,
    onClick: () -> Unit, onLong: () -> Unit, req: FocusRequester? = null,
    showPlay: Boolean = true, onFocus: (Boolean) -> Unit = {}
) {
    var f by remember { mutableStateOf(false) }
    val fired = remember { booleanArrayOf(true) }
    val scale by androidx.compose.animation.core.animateFloatAsState(if (f) 1.04f else 1f, label = "recScale")
    Column(
        Modifier.width(w)
            .zIndex(if (f) 1f else 0f)
            .graphicsLayer { scaleX = scale; scaleY = scale }
            .unlit(f)
            .then(if (req != null) Modifier.focusRequester(req) else Modifier)
            .onFocusChanged { f = it.isFocused; onFocus(it.isFocused) }
            .onPreviewKeyEvent { okLong(it, fired, onClick, onLong) }
            .cardClick(f) { onClick() }
    ) {
        Box(
            Modifier.fillMaxWidth().aspectRatio(16f / 9f)
                .then(if (f && Th.art) Modifier.artCard(RoundedCornerShape(12.dp), inset = 0.6.dp) else Modifier.border(3.dp, if (f) Th.sel else Color.Transparent, RoundedCornerShape(12.dp))).padding(3.dp)
        ) {
            Box(Modifier.fillMaxSize().clip(RoundedCornerShape(9.dp))) {
                Thumb(ch, thumb, r.title, Modifier.fillMaxSize())
                CornerShade()
                LogoBadge(ch, r.chName, Modifier.align(Alignment.BottomStart).padding(start = 8.dp, bottom = 12.dp), r.logo)
                if (topRight.isNotBlank()) {
                    Text(
                        topRight, color = if (tagKind == 1 && !Th.white) Color(0xFF1A1A1A) else Color.White,
                        fontSize = 11.sp, fontWeight = FontWeight.Bold,
                        modifier = Modifier.align(Alignment.TopEnd).padding(8.dp).clip(RoundedCornerShape(6.dp))
                            .background(if (tagKind == 1) X_GOLD else if (tagKind == 2) Color(0xDDB3262B) else Color(0xB3000000)).padding(horizontal = 7.dp, vertical = 3.dp)
                    )
                }
                if (bottomRight.isNotBlank()) {
                    Text(
                        bottomRight, color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.Medium,
                        modifier = Modifier.align(Alignment.BottomEnd).padding(8.dp).clip(RoundedCornerShape(6.dp))
                            .background(Color(0xB3000000)).padding(horizontal = 7.dp, vertical = 3.dp)
                    )
                }
                if (f && showPlay) {
                    Box(
                        Modifier.align(Alignment.Center).size(28.dp).clip(Round).background(Color.White)
                            .drawBehind {
                                // Triangle "play" centré dans le cercle (léger décalage vers la droite pour l'équilibre optique)
                                val tw = size.width * 0.34f
                                val th = size.height * 0.42f
                                val x0 = (size.width - tw) / 2f + tw * 0.08f
                                val y0 = (size.height - th) / 2f
                                val p = androidx.compose.ui.graphics.Path().apply {
                                    moveTo(x0, y0); lineTo(x0 + tw, size.height / 2f); lineTo(x0, y0 + th); close()
                                }
                                drawPath(p, Color(0xFF14213D))
                            }
                    )
                }
                if (frac != null) {
                    Box(Modifier.align(Alignment.BottomStart).fillMaxWidth().height(4.dp).background(Th.barTrack)) {
                        Box(Modifier.fillMaxWidth(frac.coerceIn(0f, 1f)).fillMaxHeight().background(X_GOLD))
                    }
                }
            }
        }
        Text(
            line1, color = Th.text, fontSize = 14.sp, fontWeight = FontWeight.Bold, maxLines = 1, softWrap = false,
            overflow = if (f) TextOverflow.Clip else TextOverflow.Ellipsis,
            modifier = Modifier.padding(top = 6.dp, start = 3.dp, end = 6.dp).then(if (f) Modifier.basicMarquee() else Modifier)
        )
        Text(line2, color = Th.sub, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(start = 3.dp, end = 6.dp))
    }
}

@Composable
private fun SecHead(title: String, sub: String) {
    Row(Modifier.padding(start = 14.dp, top = 6.dp, bottom = 2.dp), verticalAlignment = Alignment.Bottom) {
        Text(trNav(title).uppercase(), color = Th.text, fontSize = 14.sp, fontWeight = FontWeight.Bold, modifier = Modifier.pencilUnder())
        Text(tr(sub), color = Th.sub, fontSize = 12.sp, modifier = Modifier.padding(start = 12.dp))
    }
}

// ---------------------------------------------------------------------------
// Enregistrements : onglets, reprise de lecture, programmés, enregistrés
// ---------------------------------------------------------------------------
// Enregistrements quittés pour un autre écran (Réglages, Recherche…) : onglet, défilement et carte choisie retrouvés au retour.
object RecKeep {
    var keep = false; var tab = 0; var last = ""; val rowLast = HashMap<String, String>()
    var lcIdx = 0; var lcOff = 0; var cont = 0; var sched = 0; var done = 0
    var play = false      // parti regarder un enregistrement : au retour, la carte quittée est reprise
}

@Composable
fun RecordingsScreen(recs: List<Rec>, channels: List<Channel>, epg: Epg, dvrUri: String, onSend: (String, String) -> Unit, onBack: () -> Unit) {
    val ctx = LocalContext.current
    val played = remember { (RecKeep.keep && RecKeep.play).also { RecKeep.play = false } }
    val kept = remember { (RecKeep.keep && (played || (RailNav.back.isNotEmpty() && RailNav.back != "recs"))).also { RecKeep.keep = false } }
    // Arrivée normale (menu, mini lecteur) : pas un retour des Réglages ou de la Recherche, où le menu reprend la sélection.
    val fresh = remember { !played && (RailNav.back.isEmpty() || RailNav.back == "recs") }
    val onAct: (String, String) -> Unit = { a, i -> if (a == "play") RecKeep.play = true; onSend(a, i) }
    var tab by remember { mutableStateOf(if (kept) RecKeep.tab else 0) }
    // Retour : depuis Scheduled / Recorded on revient d'abord sur All
    BackHandler { if (tab != 0) tab = 0 else RailNav.focusMenu?.invoke() ?: onBack() }   // en haut : Retour ouvre le menu
    var menu by remember { mutableStateOf<Rec?>(null) }
    var ren by remember { mutableStateOf<Rec?>(null) }
    var renText by remember { mutableStateOf("") }
    var clock by remember { mutableStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) { while (true) { clock = System.currentTimeMillis(); delay(10000) } }
    val chById = remember(channels) { channels.associateBy { it.id } }
    fun thumbOf(r: Rec): String {
        if (r.thumb.isNotBlank()) return r.thumb
        val ep = chById[r.chId]?.epgId.orEmpty()
        val l = epg.progs[ep] ?: return ""
        // Le programme qui recouvre le plus la durée de l'enregistrement (les minutes avant/après décalent le début)
        return l.filter { it.icon.isNotBlank() && it.stop > r.start && it.start < r.stop }
            .maxByOrNull { minOf(it.stop, r.stop) - maxOf(it.start, r.start) }?.icon.orEmpty()
    }
    // Garde l'image dans l'enregistrement tant que le guide la connaît encore (le guide oublie les programmes passés)
    LaunchedEffect(recs, epg) {
        recs.forEach { r ->
            if (r.thumb.isBlank()) {
                val t = thumbOf(r)
                if (t.isNotBlank()) { Dvr.update(ctx, r.id) { it.copy(thumb = t) }; Dvr.cacheThumb(ctx, r.id) }
            } else if (r.thumb.startsWith("http")) Dvr.cacheThumb(ctx, r.id)
        }
    }

    val done = remember(recs) { recs.filter { it.kind == "rec" && (it.state == "done" || it.state == "failed") }.sortedByDescending { it.start } }
    val sched = remember(recs) { recs.filter { it.state == "scheduled" || it.state == "recording" }.sortedBy { it.start } }
    val watch = remember(recs, menu, ren) { done.associate { it.id to Watch.get(ctx, it.id) } }
    val cont = remember(done, watch) {
        done.filter { r ->
            val w = watch[r.id]
            r.state == "done" && w != null && w.second > 0 && w.first > 5000L && w.first < w.second * 0.95
        }.sortedByDescending { watch[it.id]!!.third }
    }
    // Stockage : le disque où sont enregistrés les fichiers (clé USB si choisie), pas la mémoire interne
    val vol = remember(recs, dvrUri) {
        fun stat(path: String): Pair<Long, Long>? = try {
            val st = android.os.StatFs(path); Pair(st.totalBytes, st.availableBytes)
        } catch (e: Exception) { null }
        var res: Pair<Long, Long>? = null
        if (dvrUri.isNotBlank()) {
            try {
                val id = android.provider.DocumentsContract.getTreeDocumentId(android.net.Uri.parse(dvrUri))
                val v = id.substringBefore(':')
                res = if (v == "primary") stat(android.os.Environment.getExternalStorageDirectory().path) else stat("/storage/$v")
                if (res == null) {
                    val sm = ctx.getSystemService(android.content.Context.STORAGE_SERVICE) as android.os.storage.StorageManager
                    for (sv in sm.storageVolumes) {
                        if (sv.uuid == v && android.os.Build.VERSION.SDK_INT >= 30) { sv.directory?.path?.let { res = stat(it) } }
                    }
                }
            } catch (e: Exception) { }
        }
        res ?: stat((ctx.getExternalFilesDir(null) ?: ctx.filesDir).path) ?: Pair(0L, 0L)
    }
    val total = vol.first
    val used = (vol.first - vol.second).coerceAtLeast(0L)

    val scope = rememberCoroutineScope()
    val tabReqs = remember { List(3) { FocusRequester() } }
    val tabJob = remember { arrayOfNulls<kotlinx.coroutines.Job>(1) }
    // Retour du lecteur : la carte quittée. Regardée jusqu'au bout, elle n'est plus dans « Continue watching » : la même dans « Recorded ».
    val landOn = remember {
        val k = RecKeep.last
        if (!played || k.length < 2) "" else {
            val id = k.substring(1)
            if (k[0] == 'c' && cont.none { it.id == id }) "d$id" else k
        }
    }
    // Place de cette carte dans sa rangée (les rangées ont pu changer pendant la lecture).
    fun rowAt(pre: Char, l: List<Rec>, was: Int): Int =
        if (landOn.isNotEmpty() && landOn[0] == pre) (l.indexOfFirst { it.id == landOn.substring(1) } - 1).coerceAtLeast(0) else if (kept) was else 0
    val lsCont = androidx.compose.foundation.lazy.rememberLazyListState(rowAt('c', cont, RecKeep.cont))
    val lsSched = androidx.compose.foundation.lazy.rememberLazyListState(rowAt('s', sched, RecKeep.sched))
    val lsDone = androidx.compose.foundation.lazy.rememberLazyListState(rowAt('d', done, RecKeep.done))
    // Comme à l'accueil : la carte sélectionnée avance, la précédente reste visible à gauche, la suivante dépasse à droite
    fun snap(ls: androidx.compose.foundation.lazy.LazyListState, idx: Int, n: Int) {
        scope.launch {
            try { ls.animateScrollToItem((idx - 1).coerceAtLeast(0)) } catch (e: Exception) { if (e is kotlinx.coroutines.CancellationException) throw e }
        }
    }
    val dfDay = remember(Lang.code) { SimpleDateFormat("EEE d", Lang.loc) }
    val dfRec = remember(Lang.code) { SimpleDateFormat("EEE d MMM", Lang.loc) }
    val dfKey = remember { SimpleDateFormat("yyyyMMdd", Locale.US) }
    fun whenTxt(t: Long): String {
        val k = dfKey.format(Date(t))
        val day = when (k) {
            dfKey.format(Date(clock)) -> tr("Today")
            dfKey.format(Date(clock + 86400000L)) -> tr("Tomorrow")
            else -> dfDay.format(Date(t))
        }
        return "$day · ${hm(t)}"
    }
    val gap = 12.dp
    val cw = 176.dp
    // Après une suppression, la sélection passe à la carte voisine (suivante, sinon précédente)
    var focusList by remember { mutableStateOf<List<Rec>>(emptyList()) }
    var focusPre by remember { mutableStateOf("") }
    var pend by remember { mutableStateOf("") }
    val reqs = remember { mutableMapOf<String, FocusRequester>() }
    // Mémoire de la sélection (comme Netflix / Google TV) : chaque rangée garde sa carte, et l'écran la dernière carte choisie.
    val rowLast = remember { HashMap<String, String>().also { if (kept) it.putAll(RecKeep.rowLast) } }
    val lastCard = remember { arrayOf(if (landOn.isNotEmpty()) landOn else if (kept) RecKeep.last else "") }
    val landed = remember { booleanArrayOf(false) }
    fun memo(rk: String, k: String) { rowLast[rk] = k; lastCard[0] = k; landed[0] = true }
    // La carte existe-t-elle encore dans sa rangée ? (supprimée, ou sortie de « Continue watching »)
    fun alive(k: String): Boolean {
        if (k.length < 2) return false
        val id = k.substring(1)
        return when (k[0]) { 'c' -> cont.any { it.id == id }; 's' -> sched.any { it.id == id }; 'd' -> done.any { it.id == id }; else -> false }
    }
    // Dernière carte + Droite : petit rebond (comme l'accueil et le VOD), la sélection ne bouge pas.
    val bumps = remember { HashMap<String, EdgeBump>() }
    val bumpPx = with(androidx.compose.ui.platform.LocalDensity.current) { 14.dp.toPx() }
    fun Modifier.endBump(rk: String, lastKey: String?): Modifier {
        val b = bumps.getOrPut(rk) { EdgeBump() }
        return this.bump(b).onPreviewKeyEvent { ev ->
            if (ev.type == androidx.compose.ui.input.key.KeyEventType.KeyDown && ev.key == androidx.compose.ui.input.key.Key.DirectionRight && lastKey != null && lastCard[0] == lastKey) { b.hit(scope, bumpPx); true } else false
        }
    }
    fun rowEnter(rk: String): FocusRequester = rowLast[rk]?.takeIf { alive(it) }?.let { reqs[it] } ?: FocusRequester.Default
    fun focusLast(): Boolean = try { val k = lastCard[0]; val r = reqs[k]; if (r != null && alive(k)) { r.requestFocus(); true } else false } catch (e: Exception) { false }
    // Sortie du menu (Droite) : retour sur la carte quittée, sinon l'onglet actif.
    DisposableEffect(Unit) {
        val f = { focusLast() || try { tabReqs[0].requestFocus(); true } catch (e: Exception) { false } }
        RailNav.returnFocus = f
        onDispose { if (RailNav.returnFocus === f) RailNav.returnFocus = null }
    }
    fun pendFocus(id: String) {
        val l = focusList
        val i = l.indexOfFirst { it.id == id }
        if (i >= 0) {
            val nb = l.getOrNull(i + 1) ?: l.getOrNull(i - 1)
            if (nb != null) pend = focusPre + nb.id
            else {
                // Rangée vide : on passe à la première carte d'une autre rangée visible
                val cands = ArrayList<Pair<String, Rec>>()
                if (tab == 0 || tab == 1) cont.firstOrNull { it.id != id }?.let { cands.add("c" to it) }
                if (tab == 0 || tab == 2) sched.firstOrNull { it.id != id }?.let { cands.add("s" to it) }
                if (tab == 0 || tab == 3) done.firstOrNull { it.id != id }?.let { cands.add("d" to it) }
                val pick = cands.firstOrNull { it.first != focusPre } ?: cands.firstOrNull()
                pend = if (pick != null) pick.first + pick.second.id else ""
            }
        }
    }
    LaunchedEffect(pend, recs) {
        if (pend.isNotEmpty()) {
            for (i in 0 until 8) {
                delay(120)
                var ok = false
                try { reqs[pend]?.requestFocus(); ok = reqs[pend] != null } catch (e: Exception) { }
                if (ok) break
            }
            pend = ""
        }
    }
    var lastRow by remember { mutableStateOf(-1) }
    val showCont = (tab == 0 || tab == 1) && cont.isNotEmpty()
    val showSched = (tab == 0 || tab == 2) && sched.isNotEmpty()
    val showDone = (tab == 0 || tab == 3) && done.isNotEmpty()
    val idxSched = if (showCont) 1 else 0
    val idxDone = idxSched + (if (showSched) 1 else 0)
    // Rangée de la carte quittée : « Continue watching » a pu apparaître au-dessus pendant la lecture.
    val landRow = remember {
        val id = landOn.drop(1)
        fun grp(l: List<Rec>) = l.groupBy { dfKey.format(Date(it.start)) }.values.indexOfFirst { g -> g.any { it.id == id } }
        if (landOn.isEmpty()) -1 else when (landOn[0]) {
            'c' -> if (showCont) 0 else -1
            's' -> if (!showSched) -1 else if (tab == 0) idxSched else grp(sched)
            else -> if (!showDone) -1 else if (tab == 0) idxDone else grp(done)
        }
    }
    val lc = androidx.compose.foundation.lazy.rememberLazyListState(if (landRow >= 0) landRow else if (kept) RecKeep.lcIdx else 0, if (kept && landRow < 0) RecKeep.lcOff else 0)
    LaunchedEffect(Unit) {
        // Dès que la carte est affichée, elle reprend la sélection.
        if (played) for (i in 0 until 25) { if (landed[0]) break; focusLast(); delay(40) }
        // À l'ouverture : la première carte est sélectionnée (sans carte, l'onglet « All »). Avant, rien ne l'était et Bas ouvrait le menu.
        else if (fresh) {
            val k = cont.firstOrNull()?.let { "c" + it.id } ?: sched.firstOrNull()?.let { "s" + it.id } ?: done.firstOrNull()?.let { "d" + it.id }
            for (i in 0 until 25) {
                if (landed[0] || RailNav.hasFocus) break
                try { if (k == null) { tabReqs[0].requestFocus(); break } else reqs[k]?.requestFocus() } catch (e: Exception) { }
                delay(40)
            }
        }
    }
    val tabFirst = remember { booleanArrayOf(kept) }
    LaunchedEffect(tab) {
        lastRow = -1
        if (tabFirst[0]) { tabFirst[0] = false; return@LaunchedEffect }   // retour d'un autre écran : on garde le défilement
        try { lc.scrollToItem(0) } catch (e: Exception) { if (e is kotlinx.coroutines.CancellationException) throw e }
    }
    DisposableEffect(Unit) {
        onDispose {
            RecKeep.keep = true; RecKeep.tab = tab; RecKeep.last = lastCard[0]
            RecKeep.rowLast.clear(); RecKeep.rowLast.putAll(rowLast)
            RecKeep.lcIdx = lc.firstVisibleItemIndex; RecKeep.lcOff = lc.firstVisibleItemScrollOffset
            RecKeep.cont = lsCont.firstVisibleItemIndex; RecKeep.sched = lsSched.firstVisibleItemIndex; RecKeep.done = lsDone.firstVisibleItemIndex
        }
    }
    // Si l'élément (titre de section ou rangée) n'est pas entièrement visible, on le ramène en haut :
    // le titre ne reste jamais caché et la rangée suivante apparaît à moitié en bas.
    fun reveal(idx: Int) {
        val aligned = lc.firstVisibleItemIndex == idx && lc.firstVisibleItemScrollOffset == 0
        if (idx != lastRow || !aligned) {
            lastRow = idx
            scope.launch {
                try { delay(70); lc.animateScrollToItem(idx) } catch (e: Exception) { if (e is kotlinx.coroutines.CancellationException) throw e }
            }
        }
    }

    @Composable
    fun SchedCard(w4: androidx.compose.ui.unit.Dp, r: Rec, ix: Int, n: Int, ls: androidx.compose.foundation.lazy.LazyListState, li: Int, lst: List<Rec>, rk: String) {
        val rec = r.kind == "rec"
        val live = r.state == "recording"
        CardWrap(w4) {
            RecCard(
                w4, chById[r.chId], r, thumbOf(r),
                tr(if (rec) (if (live) "● Recording" else "○ Record") else "⏰ Reminder"), if (rec) 2 else 0,
                "${hm(r.start)} - ${hm(r.stop)}", null,
                partOf(r.title).first,
                androidx.compose.ui.text.buildAnnotatedString {
                    withStyle(androidx.compose.ui.text.SpanStyle(color = X_GOLD)) { append(if (live) tr("Now") else whenTxt(r.start)) }
                    append(" · " + partOf(r.title).second + niceName(r.chName))
                },
                { menu = r }, { menu = r },
                showPlay = false, req = reqs.getOrPut("s" + r.id) { FocusRequester() },
                onFocus = { if (it) { focusList = lst; focusPre = "s"; memo(rk, "s" + r.id); if (ix >= 0) snap(ls, ix, n); reveal(li) } }
            )
        }
    }

    @Composable
    fun DoneCard(w4: androidx.compose.ui.unit.Dp, r: Rec, ix: Int, n: Int, ls: androidx.compose.foundation.lazy.LazyListState, li: Int, lst: List<Rec>, rk: String) {
        val isNew = watch[r.id] == null && r.state == "done"
        CardWrap(w4) {
            RecCard(
                w4, chById[r.chId], r, thumbOf(r),
                tr(if (r.state == "failed") "FAILED" else if (r.note.startsWith("Incomplete")) "INCOMPLETE" else if (isNew) "NEW" else ""), if (isNew && !r.note.startsWith("Incomplete")) 1 else 0,
                durTxt(((if (r.trimOut > 0L) r.trimOut else r.stop - r.start) - r.trimIn).coerceAtLeast(0L)), null,
                partOf(r.title).first,
                androidx.compose.ui.text.AnnotatedString(partOf(r.title).second + "${niceName(r.chName)} · ${dfRec.format(Date(r.start))}"),
                { if (r.state == "done" && r.path.isNotBlank()) onAct("play", r.id) else menu = r }, { menu = r },
                req = reqs.getOrPut("d" + r.id) { FocusRequester() },
                onFocus = { if (it) { focusList = lst; focusPre = "d"; memo(rk, "d" + r.id); if (ix >= 0) snap(ls, ix, n); reveal(li) } }
            )
        }
    }

    Box(Modifier.fillMaxSize().background(if (Th.light) Color(0xFFF2F2F2) else Th.night(255)).background(androidx.compose.ui.graphics.Brush.verticalGradient(0f to Th.header, 0.25f to Th.bgMid, 1f to Th.bgMid))) {
    // Fond discret : lueur dorée en haut à droite et anneaux fins comme le logo
    androidx.compose.foundation.Canvas(Modifier.fillMaxSize()) {
        val gold = Th.sel
        drawCircle(
            androidx.compose.ui.graphics.Brush.radialGradient(
                listOf(gold.copy(alpha = 0.13f), Color.Transparent),
                center = androidx.compose.ui.geometry.Offset(size.width * 0.92f, size.height * 0.12f), radius = size.width * 0.45f
            ),
            radius = size.width * 0.45f, center = androidx.compose.ui.geometry.Offset(size.width * 0.92f, size.height * 0.12f)
        )
        val c = androidx.compose.ui.geometry.Offset(size.width * 0.96f, size.height * 1.02f)
        for (i in 1..3) drawCircle(gold.copy(alpha = 0.07f - i * 0.015f), radius = size.height * (0.30f + i * 0.17f), center = c, style = androidx.compose.ui.graphics.drawscope.Stroke(1.5.dp.toPx()))
    }
    // Menu vertical à gauche : l'écran commence après lui ; en haut, le titre, les onglets et le stockage.
    Column(Modifier.fillMaxSize().padding(start = RAIL_W)) {
        Row(
            Modifier.fillMaxWidth().padding(start = 24.dp, end = 24.dp, top = 12.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(tr("Recordings"), color = Th.text, fontSize = 24.sp, fontWeight = FontWeight.ExtraBold, maxLines = 1, softWrap = false)
            Spacer(Modifier.width(18.dp))
            // Même barre de verre que le reste de l'app ; l'onglet s'ouvre quand on s'y pose (0,3 s, comme Google TV),
            // l'onglet actif garde son soulignement. En remontant, on revient sur l'onglet actif.
            val tabVals = listOf("All" to 0, "Scheduled" to 2, "Recorded" to 3)
            PillBar(Modifier.focusProperties { enter = { tabReqs[tabVals.indexOfFirst { it.second == tab }.coerceAtLeast(0)] } }.focusGroup()
                // Bas depuis les onglets : la carte quittée (si elle est dans l'onglet affiché), sinon la plus proche.
                .onPreviewKeyEvent { ev -> ev.type == androidx.compose.ui.input.key.KeyEventType.KeyDown && ev.key == androidx.compose.ui.input.key.Key.DirectionDown && focusLast() }) {
                Row {
                    tabVals.forEachIndexed { ti, (l, v) ->
                        var tf by remember { mutableStateOf(false) }
                        Box(
                            Modifier.focusRequester(tabReqs[ti])
                                .onFocusChanged {
                                    tf = it.isFocused
                                    tabJob[0]?.cancel()
                                    if (it.isFocused && tab != v) tabJob[0] = scope.launch { delay(300); tab = v }
                                }
                                .clickable(remember { androidx.compose.foundation.interaction.MutableInteractionSource() }, null) { tab = v }
                        ) { PillTab(trNav(l), tab == v, tf, hPad = 12.dp) }
                    }
                }
            }
            Spacer(Modifier.weight(1f))
            Column(Modifier.width(172.dp)) {
                Row(Modifier.fillMaxWidth()) {
                    Text(tr("Storage"), color = Th.sub, fontSize = 10.sp)
                    Spacer(Modifier.weight(1f))
                    Text("${bytesTxt(used)} ${tr("of")} ${bytesTxt(total)}", color = Th.sub, fontSize = 10.sp, maxLines = 1, softWrap = false)
                }
                Box(Modifier.padding(top = 3.dp).fillMaxWidth().height(3.dp).background(Th.barTrack)) {
                    Box(Modifier.fillMaxWidth(if (total > 0) (used.toFloat() / total).coerceIn(0f, 1f) else 0f).fillMaxHeight().background(X_GOLD))
                }
            }
        }
        Column(Modifier.weight(1f).fillMaxWidth().padding(start = 40.dp).padding(top = 8.dp)) {

        if (!showCont && !showSched && !showDone) {
            Text(
                tr(if (recs.none { it.kind == "rec" }) "No recordings yet. In the guide, select a future programme to record it."
                else "Nothing here yet."),
                color = Th.sub, fontSize = 16.sp, modifier = Modifier.padding(top = 12.dp)
            )
        }
        // Regroupement par jour pour les onglets Scheduled et Recorded
        fun dayLabel(t: Long, past: Boolean): String {
            val k = dfKey.format(Date(t))
            return when {
                k == dfKey.format(Date(clock)) -> tr("Today")
                !past && k == dfKey.format(Date(clock + 86400000L)) -> tr("Tomorrow")
                past && k == dfKey.format(Date(clock - 86400000L)) -> tr("Yesterday")
                else -> dfDay.format(Date(t))
            }
        }
        val schedGroups = remember(sched, clock / 3600000L) { sched.groupBy { dfKey.format(Date(it.start)) }.values.toList() }
        val doneGroups = remember(done, clock / 3600000L) { done.groupBy { dfKey.format(Date(it.start)) }.values.toList() }
        BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
            val rowPad = PaddingValues(start = 8.dp, end = 70.dp, top = 8.dp, bottom = 10.dp)
            LazyColumn(
                Modifier.fillMaxSize()
                    .graphicsLayer { compositingStrategy = androidx.compose.ui.graphics.CompositingStrategy.Offscreen }
                    .drawWithContent {
                        drawContent()
                        // Aperçu de la rangée suivante, avec un fondu tant qu'il reste des rangées en dessous
                        if (lc.canScrollForward) drawRect(
                            androidx.compose.ui.graphics.Brush.verticalGradient((if (Th.tinted) 0.9f else 0.78f) to androidx.compose.ui.graphics.Color.Black, 1f to androidx.compose.ui.graphics.Color.Transparent),
                            blendMode = androidx.compose.ui.graphics.BlendMode.DstIn
                        )
                    },
                state = lc, contentPadding = PaddingValues(top = 4.dp, bottom = maxHeight)
            ) {
                if (showCont) item(key = "cont") {
                    Column {
                        SecHead("Continue watching", "Resume where you stopped")
                        androidx.compose.foundation.lazy.LazyRow(state = lsCont, modifier = Modifier.fadeEnd(lsCont).focusProperties { enter = { rowEnter("cont") } }.focusGroup().endBump("cont", cont.lastOrNull()?.let { "c" + it.id }), horizontalArrangement = Arrangement.spacedBy(gap), contentPadding = rowPad) {
                            itemsIndexed(cont, key = { _, it -> it.id }) { ix, r ->
                                val wt = watch[r.id]!!
                                val fr = wt.first.toFloat() / wt.second
                                val pct = (fr * 100).toInt()
                                val left = (wt.second - wt.first).coerceAtLeast(0L)
                                CardWrap(cw) {
                                    RecCard(
                                        cw, chById[r.chId], r, thumbOf(r), "$pct%", 0, "", fr,
                                        r.title,
                                        androidx.compose.ui.text.buildAnnotatedString {
                                            append(niceName(r.chName) + " · ")
                                            withStyle(androidx.compose.ui.text.SpanStyle(color = X_GOLD)) { append(tr("$pct% watched")) }
                                            append(" · " + tr("${durTxt(left)} left"))
                                        },
                                        { onAct("play", r.id) }, { menu = r },
                                        req = reqs.getOrPut("c" + r.id) { FocusRequester() },
                                        onFocus = { if (it) { focusList = cont; focusPre = "c"; memo("cont", "c" + r.id); snap(lsCont, ix, 0); reveal(0) } }
                                    )
                                }
                            }
                        }
                    }
                }
                if (showSched) {
                    if (tab == 0) item(key = "sched") {
                        Column {
                            val on = sched.count { it.state == "recording" }
                            SecHead("Scheduled", listOfNotNull(if (on > 0) "$on recording now" else null, if (sched.size > on || on == 0) "${sched.size - on} upcoming" else null).joinToString(" · "))
                            androidx.compose.foundation.lazy.LazyRow(state = lsSched, modifier = Modifier.fadeEnd(lsSched).focusProperties { enter = { rowEnter("sched") } }.focusGroup().endBump("sched", sched.lastOrNull()?.let { "s" + it.id }), horizontalArrangement = Arrangement.spacedBy(gap), contentPadding = rowPad) {
                                itemsIndexed(sched, key = { _, it -> it.id }) { ix, r -> SchedCard(cw, r, ix, 0, lsSched, idxSched, sched, "sched") }
                            }
                        }
                    } else itemsIndexed(schedGroups, key = { _, g -> "s_" + g.first().id }) { gi, g ->
                        val st = androidx.compose.foundation.lazy.rememberLazyListState(rowAt('s', g, 0))
                        Column {
                            SecHead(dayLabel(g.first().start, false), "${g.size} scheduled")
                            androidx.compose.foundation.lazy.LazyRow(state = st, modifier = Modifier.fadeEnd(st).focusProperties { enter = { rowEnter("s_" + g.first().id) } }.focusGroup().endBump("s_" + g.first().id, "s" + g.last().id), horizontalArrangement = Arrangement.spacedBy(gap), contentPadding = rowPad) {
                                itemsIndexed(g, key = { _, it -> it.id }) { ix, r -> SchedCard(cw, r, ix, 0, st, gi, g, "s_" + g.first().id) }
                            }
                        }
                    }
                }
                if (showDone) {
                    if (tab == 0) item(key = "done") {
                        Column {
                            SecHead("Recorded", "Newest first · Hold OK to delete or rename")
                            androidx.compose.foundation.lazy.LazyRow(state = lsDone, modifier = Modifier.fadeEnd(lsDone).focusProperties { enter = { rowEnter("done") } }.focusGroup().endBump("done", done.lastOrNull()?.let { "d" + it.id }), horizontalArrangement = Arrangement.spacedBy(gap), contentPadding = rowPad) {
                                itemsIndexed(done, key = { _, it -> it.id }) { ix, r -> DoneCard(cw, r, ix, 0, lsDone, idxDone, done, "done") }
                            }
                        }
                    } else itemsIndexed(doneGroups, key = { _, g -> "d_" + g.first().id }) { gi, g ->
                        val st = androidx.compose.foundation.lazy.rememberLazyListState(rowAt('d', g, 0))
                        Column {
                            SecHead(dayLabel(g.first().start, true), if (gi == 0) "Newest first · Hold OK to delete or rename" else "${g.size} recorded")
                            androidx.compose.foundation.lazy.LazyRow(state = st, modifier = Modifier.fadeEnd(st).focusProperties { enter = { rowEnter("d_" + g.first().id) } }.focusGroup().endBump("d_" + g.first().id, "d" + g.last().id), horizontalArrangement = Arrangement.spacedBy(gap), contentPadding = rowPad) {
                                itemsIndexed(g, key = { _, it -> it.id }) { ix, r -> DoneCard(cw, r, ix, 0, st, gi, g, "d_" + g.first().id) }
                            }
                        }
                    }
                }
            }
        }
        }
    }
    SideRail("recs")
    }

    val r = menu
    if (r != null) {
        val cur = recs.firstOrNull { it.id == r.id }
        if (cur == null) {
            menu = null
        } else {
            PanelDialog("Options", { menu = null }, actions = { PButton("Close", { menu = null }) }, side = PSide("Recording") { _ -> RecItemCard(cur) }) {
                if (cur.state == "done" && cur.path.isNotBlank()) {
                    item { PItem("Play", "", { menu = null; onAct("play", cur.id) }, autoFocus = true, leading = { f -> VMenuIcon("play", f) }) }
                    if (Watch.get(ctx, cur.id) != null) item { PItem("Play from start", "", { Watch.clear(ctx, cur.id); menu = null; onAct("play", cur.id) }, leading = { f -> VMenuIcon("restart", f) }) }
                }
                if (cur.state == "recording") {
                    item { PItem("Stop recording", "", { pendFocus(cur.id); menu = null; onAct("stop", cur.id) }, autoFocus = true, leading = { f -> VMenuIcon("stop", f) }) }
                }
                if (cur.state == "scheduled") {
                    item { PItem(if (cur.kind == "rec") "Cancel recording" else "Remove reminder", "", { pendFocus(cur.id); menu = null; onAct("cancel", cur.id) }, autoFocus = true, leading = { f -> VMenuIcon(if (cur.kind == "rec") "unrec" else "unbell", f) }) }
                }
                if (cur.kind == "rec" && (cur.state == "done" || cur.state == "failed")) {
                    item { PItem("Rename", "", { renText = cur.title; ren = cur; menu = null }, leading = { f -> VMenuIcon("rename", f) }) }
                    item {
                        PItem(
                            "Delete", if (cur.path.isNotBlank()) "Also deletes the file" else "",
                            { pendFocus(cur.id); Watch.clear(ctx, cur.id); menu = null; onAct("delete", cur.id) }, autoFocus = cur.state == "failed", leading = { f -> VMenuIcon("clear", f) }
                        )
                    }
                }
                if (cur.note.isNotBlank()) item { PInfo(cur.note) }
            }
        }
    }
    val rn = ren
    if (rn != null) {
        PanelDialog(
            "Rename", { ren = null },
            side = PSide("Recording") { _ -> RecItemCard(rn) },
            actions = {
                PButton("Save", {
                    val t = renText.trim()
                    if (t.isNotBlank()) Dvr.update(ctx, rn.id) { it.copy(title = t) }
                    ren = null
                })
                PButton("Cancel", { ren = null })
            }
        ) {
            item { PInput("Title", renText, { renText = it }, autoFocus = true) }
        }
    }
}

// Espace autour de la carte pour que le zoom et le cadre doré ne soient pas coupés par la liste
@Composable
private fun CardWrap(w: androidx.compose.ui.unit.Dp, content: @Composable () -> Unit) {
    Box(Modifier.width(w), contentAlignment = Alignment.TopCenter) { content() }
}

// ---------------------------------------------------------------------------
// Multiview : 2 vues côte à côte au départ, puis 3 (1 grande + 2 petites), puis 4 (2 x 2).
// La première vue est toujours la grande. Le son suit la vignette sélectionnée.
// ---------------------------------------------------------------------------
@OptIn(UnstableApi::class)
@Composable
fun MultiviewScreen(main: ExoPlayer, channels: List<Channel>, epg: Epg, start: Channel?, onBack: () -> Unit) {
    BackHandler { onBack() }
    val ctx = LocalContext.current
    // Chaque lecteur garde sa chaîne (pas de rechargement) ; "order" donne l'ordre d'affichage (le premier = la grande vue).
    val slots = remember { mutableStateListOf<Channel?>(start, null, null, null) }
    val order = remember { mutableStateListOf<Int>().apply { if (start != null) add(0) } }
    var sel by remember { mutableStateOf(0) }
    var picking by remember { mutableStateOf(-1) }
    var fromPill by remember { mutableStateOf(false) }
    var justRemoved by remember { mutableStateOf(false) }
    var menuFor by remember { mutableStateOf(-1) }
    val reqs = remember { List(4) { FocusRequester() } }
    val pillReq = remember { FocusRequester() }
    val mvHdr = remember { List(4) { HdrHolder() } }
    // Retire une vue : la mise en page se réduit (4 → 3 → 2) ; le son passe à la première vue si besoin.
    fun removeView(i: Int) {
        slots[i] = null
        order.remove(i)
        if (sel == i) sel = order.firstOrNull() ?: 0
        justRemoved = true
    }
    fun freeSlot(): Int = (0 until 4).firstOrNull { slots[it] == null && it !in order } ?: -1
    // Multiview : pas de décalage audio (celui de la chaîne en direct revient à la sortie).
    DisposableEffect(Unit) {
        val prev = AudioSync.use(ctx, "")
        onDispose { AudioSync.use(ctx, prev) }
    }
    val players = remember {
        List(4) { pi ->
            ExoPlayer.Builder(ctx, PlayerPrefs.renderers(ctx))
                .setMediaSourceFactory(OneLine.gate(DefaultMediaSourceFactory(StreamHdr.factory(ctx, mvHdr[pi]))))
                .build().also { p -> OneLine.join(p) { } }
        }
    }
    // Le lecteur principal se met en pause pendant le multiview, et reprend à la sortie.
    DisposableEffect(Unit) {
        val was = main.playWhenReady
        main.playWhenReady = false
        onDispose {
            players.forEach { try { it.release() } catch (ex: Exception) { } }
            main.playWhenReady = was
        }
    }
    for (i in 0 until 4) {
        val id = slots[i]?.id
        LaunchedEffect(id) {
            val ch = slots[i]
            val p = players[i]
            try {
                if (ch == null) {
                    p.stop()
                    p.clearMediaItems()
                } else {
                    val su = StreamHdr.split(ch.url)
                    mvHdr[i].cur = su.second
                    p.setMediaItem(MediaItem.fromUri(su.first))
                    p.prepare()
                    p.playWhenReady = true
                }
            } catch (ex: Exception) { }
        }
    }
    LaunchedEffect(sel) {
        players.forEachIndexed { i, p ->
            p.trackSelectionParameters = p.trackSelectionParameters.buildUpon()
                .setTrackTypeDisabled(C.TRACK_TYPE_AUDIO, i != sel)
                .build()
            p.volume = if (i == sel) 1f else 0f
        }
    }
    // Vignettes affichées : les vues remplies, plus une tuile « + » tant qu'il y en a moins de 2.
    val addTile = if (order.size < 2) freeSlot() else -1
    val cells: List<Int> = if (addTile >= 0) order.toList() + addTile else order.toList()
    LaunchedEffect(Unit) {
        delay(200)
        try { reqs[cells.firstOrNull() ?: 0].requestFocus() } catch (ex: Exception) { }
    }
    // Retour du choix de chaîne : la sélection revient là où l'on était (la pastille « + Add » ou la vignette).
    var lastPick by remember { mutableStateOf(-1) }
    LaunchedEffect(picking) {
        if (picking == -1 && lastPick != -1) {
            delay(120)
            val showPill = order.size in 2..3
            try {
                when {
                    justRemoved -> reqs[if (sel in cells) sel else (cells.firstOrNull() ?: 0)].requestFocus()
                    fromPill && slots[lastPick] == null && showPill -> pillReq.requestFocus()
                    lastPick in cells -> reqs[lastPick].requestFocus()
                    else -> reqs[if (sel in cells) sel else (cells.firstOrNull() ?: 0)].requestFocus()
                }
            } catch (ex: Exception) { }
            justRemoved = false
        }
        if (picking != -1) lastPick = picking
    }
    // Fermeture du menu (appui long) sans ouvrir la liste : retour sur la même vignette (ou sur la vue qui a le son après un retrait).
    var lastMenu by remember { mutableStateOf(-1) }
    LaunchedEffect(menuFor) {
        if (menuFor == -1 && lastMenu != -1 && picking == -1) {
            delay(120)
            try {
                if (justRemoved || lastMenu !in cells) reqs[if (sel in cells) sel else (cells.firstOrNull() ?: 0)].requestFocus()
                else reqs[lastMenu].requestFocus()
            } catch (ex: Exception) { }
            justRemoved = false
        }
        if (menuFor != -1) lastMenu = menuFor
    }
    @Composable
    fun Cell(i: Int, m: Modifier) {
        MvCell(slots[i], players[i], sel == i && slots[i] != null, reqs[i], epg, m, { fromPill = false; picking = i }, { if (slots[i] != null) sel = i },
            onLong = if (slots[i] != null) ({ menuFor = i }) else null)
    }
    Box(Modifier.fillMaxSize().background(Th.bgBottom).padding(6.dp), contentAlignment = Alignment.Center) {
        val gap = 6.dp
        when (cells.size) {
            0, 1 -> Box(Modifier.fillMaxWidth(0.5f).aspectRatio(16f / 9f)) { Cell(cells.firstOrNull() ?: 0, Modifier.fillMaxSize()) }
            2 -> Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(gap)) {
                Cell(cells[0], Modifier.weight(1f).aspectRatio(16f / 9f))
                Cell(cells[1], Modifier.weight(1f).aspectRatio(16f / 9f))
            }
            // 1 grande vue (2/3 de la largeur) + 2 petites empilées : les trois en 16:9.
            3 -> Row(Modifier.fillMaxWidth().aspectRatio(8f / 3f), horizontalArrangement = Arrangement.spacedBy(gap)) {
                Cell(cells[0], Modifier.weight(2f).fillMaxHeight())
                Column(Modifier.weight(1f).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(gap)) {
                    Cell(cells[1], Modifier.weight(1f).fillMaxWidth())
                    Cell(cells[2], Modifier.weight(1f).fillMaxWidth())
                }
            }
            else -> Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(gap)) {
                for (rIdx in 0 until 2) {
                    Row(Modifier.weight(1f).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(gap)) {
                        for (cIdx in 0 until 2) Cell(cells[rIdx * 2 + cIdx], Modifier.weight(1f).fillMaxHeight())
                    }
                }
            }
        }
        // Pastille « + Add » en haut à droite : seulement avec 2 ou 3 vues (avec 1 vue, la tuile « + » suffit ; à 4, c'est complet).
        if (order.size in 2..3) {
            var pf by remember { mutableStateOf(false) }
            Row(
                Modifier.align(Alignment.TopEnd).padding(top = 18.dp, end = 18.dp)
                    .focusRequester(pillReq)
                    .onFocusChanged { pf = it.isFocused }
                    .clip(RoundedCornerShape(50))
                    .background(if (pf) Th.sel else Th.night(0xB3))
                    .border(if (pf) 0.dp else 1.dp, Th.divider, RoundedCornerShape(50))
                    .clickable { val f = freeSlot(); if (f >= 0) { fromPill = true; picking = f } }
                    .padding(horizontal = 16.dp, vertical = 7.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(tr("+  Add view"), color = if (pf) Th.bgBottom else Th.text, fontSize = 14.sp, fontWeight = FontWeight.Bold)
            }
        }
    }
    // Appui long sur OK : petit menu (comme Apple TV) — changer de chaîne ou retirer la vue.
    val mi = menuFor
    if (mi in 0..3 && slots[mi] != null) {
        val close = { menuFor = -1 }
        val mNo = order.indexOf(mi) + 1
        PanelDialog("View $mNo · " + niceName(slots[mi]!!.name), close, actions = { PButton("Close", close) }) {
            item { PItem("Change channel", "", { fromPill = false; picking = mi; menuFor = -1 }, autoFocus = true, leading = { f -> VMenuIcon("list", f) }) }
            item { PItem("Remove this view", "", { removeView(mi); menuFor = -1 }, leading = { f -> VMenuIcon("remove", f) }) }
        }
    }
    val pi = picking
    if (pi in 0..3) {
        // Deux colonnes : catégories à gauche (sans icône), chaînes de la catégorie à droite (picon + nom).
        val mvCats = remember(channels) { channels.map { it.cat }.distinct() }
        var mvCat by remember(pi) { mutableStateOf(slots[pi]?.cat?.takeIf { it in mvCats } ?: mvCats.firstOrNull().orEmpty()) }
        val mvNavF = remember(pi) { booleanArrayOf(false) }
        val viewNo = order.indexOf(pi).let { if (it >= 0) it + 1 else order.size + 1 }
        val mvNav = SNav(mvCat, mvNavF, mvCats.map { it to own(it) }, head = { PanelHead("View $viewNo") }, icons = false, focusGo = true) { mvCat = it }
        DarkZone()
        PanelDialogHost({ picking = -1 }) {
            SNavFrame(mvNav) {
                val inCat = channels.filter { it.cat == mvCat }
                val curId = slots[pi]?.id
                // Nouvelle catégorie : liste remise en haut.
                key(mvCat) {
                PanelShell(
                    own(mvCat), { picking = -1 }, false,
                    scrollTo = (if (slots[pi] != null) 1 else 0) + inCat.indexOfFirst { it.id == curId }.coerceAtLeast(0)
                ) {
                    if (slots[pi] != null) {
                        item { PItem("Remove this view", "", { removeView(pi); picking = -1 }, autoFocus = inCat.none { it.id == curId }) }
                    }
                    itemsIndexed(inCat, key = { i, c -> "${c.id}_$i" }) { idx, c ->
                        PItem(
                            own(niceName(c.name)), own(epg.now(c.epgId)?.title.orEmpty()),
                            { if (pi !in order) order.add(pi); slots[pi] = c; sel = pi; picking = -1 },
                            autoFocus = if (curId != null) c.id == curId else idx == 0, icon = c.icon
                        )
                    }
                }
                }
            }
        }
    }
}

@OptIn(UnstableApi::class)
@Composable
private fun MvCell(
    ch: Channel?, pl: ExoPlayer, selected: Boolean, req: FocusRequester, epg: Epg,
    modifier: Modifier, onClick: () -> Unit, onFocus: () -> Unit, onLong: (() -> Unit)? = null
) {
    var f by remember { mutableStateOf(false) }
    // Appui court sur OK = choisir la chaîne ; appui long = menu (seulement sur une vue remplie), comme les autres appuis longs de l'app.
    val fired = remember { booleanArrayOf(false) }
    Box(
        modifier
            .focusRequester(req)
            .onFocusChanged { f = it.isFocused; if (it.isFocused) onFocus() }
            .onPreviewKeyEvent { if (onLong == null) false else okLong(it, fired, onClick, onLong) }
            .clip(RoundedCornerShape(12.dp))
            .background(Th.mvCell)
            .border(if (f) 3.dp else 1.dp, if (f) Th.sel else Th.divider, RoundedCornerShape(12.dp))
            .clickable { onClick() }
    ) {
        if (ch != null) {
            AndroidView(
                factory = {
                    PlayerView(it).apply {
                        useController = false
                        isFocusable = false
                        this.player = pl
                        setErrorMessageProvider { _ -> android.util.Pair(0, "") }
                    }
                },
                modifier = Modifier.fillMaxSize().padding(2.dp)
            )
            Row(
                Modifier.align(Alignment.BottomStart).padding(12.dp).clip(RoundedCornerShape(8.dp)).background(Th.night(0xB3))
                    .padding(horizontal = 10.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(niceName(ch.name), color = Th.text, fontSize = 13.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                if (selected) {
                    Spacer(Modifier.width(8.dp))
                    Text("AUDIO", color = Th.sel, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                }
            }
        } else {
            Text(
                tr("+  Add a channel"), color = Th.sub, fontSize = 18.sp, textAlign = TextAlign.Center,
                modifier = Modifier.align(Alignment.Center)
            )
        }
    }
}


// Aperçu muet dans les cartes (accueil et mini-lecteur) : démarre dès qu'on se pose sur une carte
// et dure tant qu'on reste dessus. OK ouvre la chaîne ; la chaîne d'arrière-plan ne change jamais toute seule.
// Vrai pendant une mise à jour des chaînes / du guide (affiche un cercle de chargement dans les réglages).
object SyncState {
    var busy by mutableStateOf(false)
}

class CardPreview(val player: ExoPlayer, val hdr: HdrHolder = HdrHolder()) {
    var focusId by mutableStateOf<Int?>(null)
    var pvId by mutableStateOf<Int?>(null)
    var ready by mutableStateOf(false)
    fun focus(id: Int, on: Boolean) {
        if (on) focusId = id else if (focusId == id) focusId = null
    }
}

@Composable
fun rememberCardPreview(ch: List<Channel>, curId: Int?): CardPreview {
    val ctx = LocalContext.current
    val cp = remember {
        val hdrH = HdrHolder()
        val http = androidx.media3.datasource.DefaultHttpDataSource.Factory()
            .setAllowCrossProtocolRedirects(true)
            .setUserAgent("VLC/3.0.18 LibVLC/3.0.18")
            .setConnectTimeoutMs(15000)
            .setReadTimeoutMs(15000)
        val p = ExoPlayer.Builder(ctx)
            .setMediaSourceFactory(
                OneLine.gate(androidx.media3.exoplayer.source.DefaultMediaSourceFactory(
                    StreamHdr.factory(ctx, hdrH)
                ))
            ).build()
        OneLine.join(p) { }
        p.volume = 0f
        p.trackSelectionParameters = p.trackSelectionParameters.buildUpon()
            .setTrackTypeDisabled(C.TRACK_TYPE_AUDIO, true).build()
        val c = CardPreview(p, hdrH)
        p.addListener(object : androidx.media3.common.Player.Listener {
            override fun onRenderedFirstFrame() { c.ready = true }
        })
        c
    }
    DisposableEffect(Unit) { onDispose { try { cp.player.release() } catch (e: Exception) { } } }
    // Relancé aussi quand la chaîne en cours change : une carte qui vient d'être lancée repasse sur sa vignette.
    LaunchedEffect(cp.focusId, curId) {
        cp.pvId = null
        cp.ready = false
        try { cp.player.stop(); cp.player.clearMediaItems() } catch (e: Exception) { }
        val id = cp.focusId
        val c = if (id != null) ch.firstOrNull { it.id == id } else null
        val on = ctx.getSharedPreferences("iptv_player", 0).getBoolean("cardPreview", true)
        // Abonnement à une seule connexion : pas d'aperçu, il couperait la chaîne en cours.
        if (c != null && on && c.id != curId && OneLine.key(c.url).isEmpty()) {
            delay(1500) // l'aperçu ne démarre qu'après 1,5 s sur la même carte (défilement fluide, moins de connexions)
            try {
                val su = StreamHdr.split(c.url)
                cp.hdr.cur = su.second
                cp.player.setMediaItem(MediaItem.fromUri(su.first))
                cp.player.prepare()
                cp.player.playWhenReady = true
                cp.pvId = c.id
            } catch (e: Exception) { }
        }
    }
    return cp
}
