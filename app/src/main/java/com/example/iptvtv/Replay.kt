package com.example.iptvtv

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.unit.Dp
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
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
object ReplayState { var chId = 0; var day = 0; var progStart = 0L
    // Replay quitté pour un autre écran (Réglages, Recherche…) : le programme choisi, retrouvé au retour.
    var keep = false; var keepProg = 0L; var keepChips = false }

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
            // Le guide le plus récent fait foi : un programme frais remplace tout ancien programme qui chevauche
            // son créneau (horaire corrigé 12:35 -> 12:40 : plus de doublon). Le reste du passé est gardé.
            val freshK = fresh.filter { it.start >= keep }
            val fLo = freshK.minOfOrNull { it.start } ?: Long.MAX_VALUE
            val fHi = freshK.maxOfOrNull { it.stop } ?: Long.MIN_VALUE
            val byStart = LinkedHashMap<Long, Prog>()
            for (p in old) {
                if (p.start < keep) continue
                val hit = p.stop > fLo && p.start < fHi && freshK.any { f -> p.start < f.stop && p.stop > f.start }
                if (!hit) byStart[p.start] = p
            }
            for (p in freshK) byStart[p.start] = p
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
        val m = RX.find(Catchup.arcUrl(ch)) ?: return@withContext emptyList()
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
    // Deux versions du même créneau (anciennes données mémorisées avant ce correctif, ou deux guides) :
    // si deux programmes se recouvrent sur plus de la moitié du plus court, on n'en garde qu'un
    // (celui avec vignette, sinon le plus récent). Les très courts programmes voisins (1 min de chevauchement) restent.
    val guide = ArrayList<Prog>()
    for (p in byStart.values.sortedBy { it.start }) {
        val last = guide.lastOrNull()
        if (last != null) {
            val ov = minOf(last.stop, p.stop) - maxOf(last.start, p.start)
            val shorter = minOf(last.stop - last.start, p.stop - p.start).coerceAtLeast(60000L)
            if (ov > shorter / 2) {
                guide[guide.size - 1] = if (p.icon.isBlank() && last.icon.isNotBlank()) last else p
                continue
            }
        }
        guide.add(p)
    }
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

// Écran Replay "Rewind" : l'image du programme sélectionné en plein écran, ses infos à gauche,
// et en bas un ruban des dernières 24 h de la chaîne, jusqu'au direct. En-tête comme l'accueil.
@Composable
fun ReplayScreen(
    chans: List<Channel>, epg: Epg, onLive: (Channel) -> Unit, onPlay: (Channel, Prog) -> Unit,
    countryName: String = "", onCountry: () -> Unit = {}, onBack: () -> Unit
) {
    val ctx = LocalContext.current
    val list = remember(chans) { chans.filter { Catchup.liveOk(it) } }
    var selId by remember { mutableStateOf(list.firstOrNull { it.id == ReplayState.chId }?.id ?: list.firstOrNull()?.id ?: 0) }
    if (list.isNotEmpty() && list.none { it.id == selId }) selId = list.first().id
    val sel = list.firstOrNull { it.id == selId }
    var nowMs by remember { mutableStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) { while (true) { delay(30000); nowMs = System.currentTimeMillis() } }
    val today = remember { dayStart(System.currentTimeMillis()) }
    val scope = rememberCoroutineScope()

    // Changement de chaîne : l'ancienne liste reste affichée jusqu'à ce que la nouvelle soit prête (pas de « Loading… » éclair).
    // apiId = la chaîne dont la liste est affichée ; selId = la chaîne choisie dans l'en-tête.
    var api by remember { mutableStateOf<List<Prog>?>(null) }
    var apiId by remember { mutableStateOf(selId) }
    var slow by remember { mutableStateOf(false) }
    LaunchedEffect(selId) {
        val c = sel ?: return@LaunchedEffect
        slow = false
        val sj = launch { delay(400); slow = true }
        delay(150)
        val r = ReplayData.load(c)
        sj.cancel()
        api = r; apiId = c.id
        slow = false
    }
    val stale = apiId != selId
    val dimA by androidx.compose.animation.core.animateFloatAsState(if (stale && slow) 0.4f else 1f, label = "rpdim")
    val items = remember(api, apiId, epg) {
        val c = list.firstOrNull { it.id == apiId }
        if (c == null) emptyList() else {
            // Le guide actuel a priorité : un programme mémorisé n'est gardé que s'il ne chevauche aucun programme actuel.
            val cur = epg.progs[c.epgId] ?: emptyList()
            val cLo = cur.minOfOrNull { it.start } ?: Long.MAX_VALUE
            val cHi = cur.maxOfOrNull { it.stop } ?: Long.MIN_VALUE
            val stored = ReplayStore.get(ctx, c.epgId).filter { s -> !(s.stop > cLo && s.start < cHi && cur.any { f -> s.start < f.stop && s.stop > f.start }) }
            buildItems(c, stored + cur, api, System.currentTimeMillis())
        }
    }
    // Le ruban : ce qui se rejoue, puis le direct (il se termine au direct).
    // Le ruban n'apparaît qu'une fois la liste complète (sinon il change sous les yeux et "saute").
    val shown = remember(items, nowMs, api) { if (api == null) emptyList() else items.filter { it.replay || (it.p.start <= nowMs && nowMs < it.p.stop) } }
    val cardReqs = remember(shown) { List(shown.size) { FocusRequester() } }
    // Retour de Recherche / Réglages / Multiview : on retrouve le programme choisi (le menu rouvre sur leur icône).
    val kept = remember { (ReplayState.keep && RailNav.back.isNotEmpty() && RailNav.back != "replay").also { ReplayState.keep = false } }
    var restore by remember { mutableStateOf(if (kept && ReplayState.keepProg != 0L) ReplayState.keepProg else ReplayState.progStart) }
    // Carte d'arrivée : celle relancée (retour du lecteur), sinon le direct (la dernière).
    val targetIdx = remember(shown) {
        val ri = if (restore != 0L) shown.indexOfFirst { it.p.start == restore } else -1
        if (ri >= 0) ri else shown.lastIndex
    }
    var focIdx by remember { mutableStateOf(-1) }
    // Nouvelle liste affichée : la sélection repart de la carte d'arrivée.
    LaunchedEffect(apiId) { focIdx = -1 }
    val foc = shown.getOrNull(focIdx) ?: shown.getOrNull(targetIdx)
    val chipReqs = remember(list) { List(list.size) { FocusRequester() } }
    val chipJob = remember { arrayOfNulls<kotlinx.coroutines.Job>(1) }
    val coOff = if (countryName.isNotEmpty()) 1 else 0
    val chipState = rememberLazyListState(initialFirstVisibleItemIndex = (list.indexOfFirst { it.id == selId } - 1 + coOff).coerceAtLeast(0))
    val chipBar = remember { BarGlide() }   // glissement de la barre (le même que le football)
    var ribbonFocus by remember { mutableStateOf(false) }
    var firstOpen by remember { mutableStateOf(true) }

    // Ouverture (ou retour du lecteur) : la sélection va sur le ruban. Changement de chaîne : elle reste sur l'onglet.
    LaunchedEffect(apiId, api != null) {
        if (api == null || shown.isEmpty()) return@LaunchedEffect
        val t = targetIdx
        if (firstOpen || restore != 0L) {
            firstOpen = false
            restore = 0L
            focIdx = t
            // Retour d'un autre écran : la sélection reste au menu ; elle reviendra sur ce programme en le quittant.
            if (kept) return@LaunchedEffect
            delay(120)
            try { cardReqs[t].requestFocus() } catch (e: Exception) { }
        } else focIdx = t
    }
    // La chaîne en cours dans l'en-tête : la barre défile d'abord jusqu'à elle (sinon, hors de l'écran, la sélection se perdait).
    fun focusChip() {
        val i = list.indexOfFirst { it.id == selId }
        if (i < 0) return
        scope.launch {
            try { chipState.scrollToItem((i - 1 + coOff).coerceAtLeast(0)) } catch (e: Exception) { }
            for (k in 0 until 6) { try { chipReqs[i].requestFocus(); break } catch (e: Exception) { }; delay(16) }
        }
    }
    fun focusRibbon() {
        val i = focIdx.coerceIn(0, (shown.size - 1).coerceAtLeast(0))
        try { cardReqs.getOrNull(i)?.requestFocus() } catch (e: Exception) { }
    }
    // Chaîne sans rien à revoir : la sélection reste sur les chaînes de l'en-tête.
    LaunchedEffect(api, apiId) {
        if (api != null && !stale && shown.isEmpty()) {
            delay(150)
            try { chipReqs.getOrNull(list.indexOfFirst { it.id == selId })?.requestFocus() } catch (e: Exception) { }
        }
    }

    // La barre des chaînes a-t-elle le focus ? (sinon la chaîne choisie n'est qu'un contour)
    var chipsFocus by remember { mutableStateOf(false) }
    // Retour : d'abord la chaîne en cours dans l'en-tête (comme les onglets de Netflix), puis le menu.
    BackHandler { if (!chipsFocus && list.isNotEmpty()) focusChip() else RailNav.focusMenu?.invoke() ?: onBack() }   // en haut : Retour ouvre le menu
    // Sortie du menu (Droite) : retour là où on était : la chaîne en cours de l'en-tête, ou le ruban.
    var lastChips by remember { mutableStateOf(kept && ReplayState.keepChips) }
    val played = remember { booleanArrayOf(false) }
    val keepNow = rememberUpdatedState(Triple(shown, focIdx, lastChips))
    DisposableEffect(Unit) {
        onDispose {
            val (sh, fi, lc) = keepNow.value
            ReplayState.keep = !played[0]
            ReplayState.keepProg = sh.getOrNull(fi)?.p?.start ?: 0L
            ReplayState.keepChips = lc
        }
    }
    LaunchedEffect(chipsFocus, ribbonFocus) { if (chipsFocus) lastChips = true else if (ribbonFocus) lastChips = false }
    val retNow = androidx.compose.runtime.rememberUpdatedState({
        if (lastChips && list.isNotEmpty()) { focusChip(); true } else if (shown.isNotEmpty()) { focusRibbon(); true } else false
    })
    DisposableEffect(Unit) {
        val f = { retNow.value() }
        RailNav.returnFocus = f
        onDispose { if (RailNav.returnFocus === f) RailNav.returnFocus = null }
    }
    val btnReq = remember { FocusRequester() }
    var btnTick by remember { mutableStateOf(0) }
    val base = if (Th.tinted) Th.veil else Th.bgBottom
    val vk = if (Th.tinted) 0.78f else 1f      // Electric : voile sombre et léger
    Box(Modifier.fillMaxSize()) {
        // 1. Fond : la vidéo en cours (derrière l'écran), sous des voiles en dégradé.
        // Voiles aux couleurs du thème : texte lisible à gauche et en bas, image visible à droite
        // Même fondu que la liste horizontale : sombre à gauche, coin haut gauche ombré en arc, vidéo visible à droite.
        Box(Modifier.fillMaxSize().background(Brush.horizontalGradient(0f to base.copy(alpha = 0.98f * vk), 0.32f to base.copy(alpha = 0.91f * vk), 0.51f to base.copy(alpha = 0.64f * vk), 0.69f to base.copy(alpha = 0.25f * vk), 0.87f to base.copy(alpha = 0.06f * vk), 1f to Color.Transparent)))
        Box(Modifier.fillMaxSize().drawWithContent {
            drawRect(Brush.radialGradient(
                0f to base.copy(alpha = 0.60f * vk), 0.45f to base.copy(alpha = 0.35f * vk), 0.75f to base.copy(alpha = 0.10f * vk), 1f to Color.Transparent,
                center = androidx.compose.ui.geometry.Offset.Zero, radius = size.width * 0.67f
            ))
        })
        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0f to base.copy(alpha = 0.35f * vk), 0.18f to Color.Transparent, 0.5f to base.copy(alpha = 0.2f * vk), 0.72f to base.copy(alpha = 0.92f * vk), 1f to base.copy(alpha = if (Th.tinted) 0.8f else 1f))))

        // Menu vertical à gauche (avec le pays du Replay) : l'écran commence après lui.
        Column(Modifier.fillMaxSize().padding(start = RAIL_W)) {
            // 2. En haut : le titre et les chaînes avec replay
            Row(
                Modifier.fillMaxWidth().padding(start = 24.dp, end = 24.dp, top = 12.dp, bottom = 4.dp)
                    .onPreviewKeyEvent {
                        if (it.type == androidx.compose.ui.input.key.KeyEventType.KeyDown && it.key == androidx.compose.ui.input.key.Key.DirectionDown && shown.isNotEmpty()) { if (!stale) focusRibbon(); true } else false
                    },
                verticalAlignment = Alignment.CenterVertically
            ) {
                PillTitle("Replay", nowMs)
                Spacer(Modifier.width(18.dp))
                PillBar(Modifier.weight(1f), fadeStart = chipState.canScrollBackward, fadeEnd = chipState.canScrollForward) {
                androidx.compose.foundation.lazy.LazyRow(
                    state = chipState,
                    modifier = Modifier.fillMaxWidth().onPlaced { chipBar.co[0] = it }.onFocusChanged { chipsFocus = it.hasFocus },
                    contentPadding = PaddingValues(start = 0.dp, end = 60.dp)
                ) {
                    // Pays : un filtre, pas une chaîne → globe + séparateur (comme la liste horizontale et le guide).
                    if (countryName.isNotEmpty()) item(key = "country") {
                        var gf by remember { mutableStateOf(false) }
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Box(
                                Modifier.padding(horizontal = 2.dp)
                                    .onFocusChanged { gf = it.isFocused }
                                    .clickable(remember { androidx.compose.foundation.interaction.MutableInteractionSource() }, null) { onCountry() }
                            ) { PillTab(countryName, false, gf, globe = true, hPad = 11.dp) }
                            PillDivider()
                        }
                    }
                    itemsIndexed(list, key = { _, c -> c.id }) { i, c ->
                        // Marge autour de l'onglet : agrandi quand il est sélectionné, il reste dans la zone (plus de bord coupé).
                        // Onglet sélectionné gardé en 2e position (jamais collé au bord droit, où il serait coupé).
                        // Barre de verre (comme le guide) : la chaîne choisie est une pastille pleine de la couleur du thème.
                        var cf by remember { mutableStateOf(false) }
                        Box(
                            Modifier.then(ownBarScroll(chipBar)).padding(horizontal = 2.dp)
                                .focusRequester(chipReqs[i])
                                .onFocusChanged { fs ->
                                    val was = cf
                                    cf = fs.isFocused
                                    if (fs.hasFocus) chipBar.go(scope, chipState, (i - 1 + coOff).coerceAtLeast(0))
                                    // Comme le guide : la chaîne s'ouvre quand on s'arrête 0,3 s dessus (sans OK) ; le pays reste sur OK.
                                    if (fs.isFocused && selId != c.id) {
                                        chipJob[0]?.cancel()
                                        chipJob[0] = scope.launch {
                                            delay(300)
                                            if (selId != c.id) { selId = c.id; ReplayState.chId = c.id; ReplayState.progStart = 0L; restore = 0L }
                                        }
                                    } else if (was && !fs.isFocused) chipJob[0]?.cancel()
                                }
                                .clickable(remember { androidx.compose.foundation.interaction.MutableInteractionSource() }, null) {
                                    if (selId != c.id) { selId = c.id; ReplayState.chId = c.id; ReplayState.progStart = 0L; restore = 0L }
                                }
                        ) {
                            PillTab(niceName(c.name), c.id == selId, cf, active = chipsFocus, icon = c.icon, invert = c.invert, hPad = 11.dp)
                        }
                    }
                }
                }
            }
            if (list.isEmpty()) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text(tr("None of your channels offer replay."), color = Th.sub, fontSize = 18.sp)
                }
                return@Column
            }

            // 3. Le programme sélectionné
            val c = list.firstOrNull { it.id == apiId } ?: sel!!
            // Zone d'infos : hauteur limitée (le reste de l'écran), contenu compact pour ne jamais déborder sur le ruban.
            // Les boutons sont fixés en bas de la zone : ils ne bougent plus selon la longueur du titre / de la description.
            Box(Modifier.padding(start = 48.dp, top = 16.dp).width(400.dp).weight(1f).graphicsLayer { alpha = dimA }) {
            Column(Modifier.fillMaxSize().padding(bottom = 40.dp).clipToBounds()
                // Mesuré sans limite de hauteur : rien n'est jamais écrasé (le surplus éventuel est coupé, pas comprimé).
                .wrapContentHeight(Alignment.Top, unbounded = true)) {
                if (foc != null) {
                    val p = foc.p
                    val live = p.start <= nowMs && nowMs < p.stop
                    val ago = ((nowMs - p.stop) / 60000L).coerceAtLeast(0L)
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        // Programme en cours : « NOW » (comme la liste des chaînes), plus de rouge « LIVE ».
                        val badge = tr(if (live) "NOW" else if (ago < 60) "AIRED ${ago} MIN AGO" else "AIRED ${ago / 60} H AGO")
                        val bc = if (live) Th.text else Th.sel
                        Text(
                            badge, color = bc, fontSize = 11.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.sp,
                            modifier = Modifier.clip(RoundedCornerShape(4.dp)).background(bc.copy(alpha = 0.16f)).padding(horizontal = 7.dp, vertical = 3.dp)
                        )
                        Spacer(Modifier.width(10.dp))
                        val dl = if (dayStart(p.start) == today) "" else tr("Yesterday") + " · "
                        Text(dl + hm(p.start) + " – " + hm(p.stop) + (if (p.cat.isNotBlank()) " · " + p.cat else ""), color = Th.sub, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    Text(
                        p.title.ifBlank { niceName(c.name) }, color = Th.text, fontSize = 22.sp, fontWeight = FontWeight.ExtraBold,
                        lineHeight = 26.sp, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 8.dp)
                    )
                    if (p.desc.isNotBlank()) {
                        // 4 lignes : la 1re contient souvent l'année / la classification (fournisseur), il reste 2 lignes de texte.
                        // Défilement lent comme la liste horizontale (même composant, même vitesse).
                        SlowDesc(p.desc, Modifier.padding(top = 6.dp).fillMaxWidth().height(76.dp))
                    }
                } else {
                    // Le message n'apparaît que si le chargement dure (plus de 0,4 s).
                    if (api != null) Text(tr("Nothing to replay yet on this channel."), color = Th.sub, fontSize = 16.sp)
                    else if (slow) Text(tr("Loading…"), color = Th.sub, fontSize = 16.sp)
                }
            }
            if (foc != null) Box(Modifier.align(Alignment.BottomStart)) {
                    val p = foc.p
                    val live = p.start <= nowMs && nowMs < p.stop
                    // Boutons (atteints avec Haut depuis le ruban) : Watch live, ou Resume + Play from start, ou Play from start.
                    val w = remember(c.id, p.start, foc, btnTick) { Watch.get(ctx, "cu_${c.id}_${p.start}") }
                    val canResume = !live && w != null && w.first > 5000L && w.second > 0L && w.first < w.second * 0.95
                    val play = { played[0] = true; ReplayState.chId = c.id; ReplayState.progStart = p.start; onPlay(c, p) }
                    Row(
                        Modifier.onPreviewKeyEvent {
                            if (it.type != androidx.compose.ui.input.key.KeyEventType.KeyDown) false
                            else when (it.key) {
                                androidx.compose.ui.input.key.Key.DirectionDown -> { focusRibbon(); true }
                                androidx.compose.ui.input.key.Key.DirectionUp -> { focusChip(); true }
                                else -> false
                            }
                        },
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        when {
                            live -> RBtn(tr("Watch live"), btnReq) { played[0] = true; onLive(c) }
                            canResume -> {
                                RBtn(tr("Resume") + " " + mmss(w!!.first), btnReq) { play() }
                                RBtn(tr("Play from start"), null) { Watch.clear(ctx, "cu_${c.id}_${p.start}"); btnTick++; play() }
                            }
                            else -> RBtn(tr("Play from start"), btnReq) { play() }
                        }
                    }
            }
            }

            // 4. Le ruban des dernières 24 h
            if (shown.isNotEmpty()) {
                val ws = shown.first().p.start
                val span = (nowMs - ws).coerceAtLeast(1L)
                val fp = foc?.p
                val frac = if (fp == null) 1f else ((fp.start - ws).toFloat() / span).coerceIn(0f, 1f)
                Column(Modifier.fillMaxWidth().padding(start = 48.dp, end = 48.dp, top = 8.dp).graphicsLayer { alpha = dimA }) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text(tr(if (dayStart(ws) == today) "Today" else "Yesterday") + " " + hm(ws), color = Th.sub, fontSize = 12.sp)
                        Spacer(Modifier.weight(1f))
                        Text(tr("NOW"), color = Th.text, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                    }
                    BoxWithConstraints(Modifier.fillMaxWidth().padding(top = 6.dp).height(13.dp)) {
                        Box(Modifier.align(Alignment.CenterStart).fillMaxWidth().height(3.dp).clip(RoundedCornerShape(2.dp)).background(Th.text.copy(alpha = 0.15f)))
                        Box(Modifier.align(Alignment.CenterStart).fillMaxWidth(frac).height(3.dp).clip(RoundedCornerShape(2.dp)).background(Th.sel))
                        Box(Modifier.align(Alignment.CenterStart).offset(x = (maxWidth - 13.dp) * frac).size(13.dp).clip(androidx.compose.foundation.shape.CircleShape).background(Th.sel))
                    }
                }
                // Nouvelle liste à chaque chaîne, déjà placée sur la bonne carte : pas d'aller-retour.
                key(apiId) {
                val rowState = rememberLazyListState(initialFirstVisibleItemIndex = (targetIdx - 1).coerceAtLeast(0))
                androidx.compose.foundation.lazy.LazyRow(
                    state = rowState,
                    modifier = Modifier.fillMaxWidth().height(184.dp).graphicsLayer { alpha = dimA }
                        .onFocusChanged { ribbonFocus = it.hasFocus }
                        .onPreviewKeyEvent {
                            if (it.type == androidx.compose.ui.input.key.KeyEventType.KeyDown && it.key == androidx.compose.ui.input.key.Key.DirectionUp) {
                                // Haut : les boutons du programme (sinon les chaînes).
                                try { btnReq.requestFocus() } catch (e: Exception) {
                                    try { chipReqs.getOrNull(list.indexOfFirst { x -> x.id == selId })?.requestFocus() } catch (e2: Exception) { }
                                }
                                true
                            } else false
                        },
                    // Marge en haut : la carte sélectionnée grandit vers le haut sans couvrir la ligne du temps.
                    contentPadding = PaddingValues(start = 48.dp, end = 120.dp, top = 28.dp),
                    horizontalArrangement = Arrangement.spacedBy(16.dp)
                ) {
                    itemsIndexed(shown, key = { i, ri -> "${ri.p.start}_$i" }) { i, ri ->
                        val p = ri.p
                        val live = p.start <= nowMs && nowMs < p.stop
                        val w = remember(c.id, p.start) { Watch.get(ctx, "cu_${c.id}_${p.start}") }
                        RCard(c, p, live, if (dayStart(p.start) == today) "" else "Yesterday", w, cardReqs[i], {
                            focIdx = i
                            scope.launch { try { rowState.animateScrollToItem((i - 1).coerceAtLeast(0)) } catch (e: Exception) { if (e is kotlinx.coroutines.CancellationException) throw e } }
                        }) {
                            played[0] = true
                            if (live) onLive(c)
                            else { ReplayState.chId = c.id; ReplayState.progStart = p.start; onPlay(c, p) }
                        }
                    }
                }
                }
                // Marge sous le ruban : les titres restent loin du bord de l'écran.
                Spacer(Modifier.height(24.dp))
            }
        }
        // Pays du Replay (seulement ceux qui ont du replay) ; vide = pas de bouton pays.
        SideRail("replay", countryName, onCountry)
    }
}

// Petit bouton du programme : discret au repos, blanc plein (thème) quand il a le focus.
@Composable
private fun RBtn(label: String, req: FocusRequester?, onClick: () -> Unit) {
    var f by remember { mutableStateOf(false) }
    val sh = RoundedCornerShape(16.dp)
    val bg = if (f) (if (Th.solidFocus) Th.focusBg else Th.text) else Th.text.copy(alpha = 0.14f)
    val ink = if (f) (if (Th.solidFocus) Th.focusText else Th.bgBottom.copy(alpha = 1f)) else Th.text
    Row(
        Modifier.then(if (req != null) Modifier.focusRequester(req) else Modifier)
            .onFocusChanged { f = it.isFocused }
            .clip(sh).background(bg)
            .then(if (f) Modifier.glassFrame(sh, width = 2.dp) else Modifier)
            .clickable { onClick() }
            .padding(horizontal = 13.dp, vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        androidx.compose.foundation.Canvas(Modifier.size(9.dp)) {
            drawPath(androidx.compose.ui.graphics.Path().apply {
                moveTo(size.width * 0.12f, 0f); lineTo(size.width, size.height / 2f); lineTo(size.width * 0.12f, size.height); close()
            }, ink)
        }
        Spacer(Modifier.width(7.dp))
        Text(label, color = ink, fontSize = 13.sp, fontWeight = FontWeight.Bold, maxLines = 1)
    }
}

private fun mmss(ms: Long): String {
    val s = ms / 1000
    val h = s / 3600; val m = (s % 3600) / 60; val sec = s % 60
    return if (h > 0) "%d:%02d:%02d".format(h, m, sec) else "%d:%02d".format(m, sec)
}

@Composable
private fun RCard(c: Channel, p: Prog, live: Boolean, dayLabel: String, w: Triple<Long, Long, Long>?, req: FocusRequester, onFocused: () -> Unit, onClick: () -> Unit) {
    var f by remember { mutableStateOf(false) }
    val sc by androidx.compose.animation.core.animateFloatAsState(if (f) 1.12f else 1f, label = "rcard")
    Column(
        Modifier.width(176.dp).graphicsLayer { scaleX = sc; scaleY = sc; transformOrigin = androidx.compose.ui.graphics.TransformOrigin(0.5f, 1f) }
            .focusRequester(req)
            .onFocusChanged { f = it.isFocused; if (it.isFocused) onFocused() }
            .cardClick(f) { onClick() }
    ) {
        Box(
            Modifier.fillMaxWidth().aspectRatio(16f / 9f).clip(RoundedCornerShape(10.dp))
                .then(
                    // Carte choisie : même cadre verre que la liste horizontale, le guide et l'accueil.
                    if (f) Modifier.glassFrame(RoundedCornerShape(10.dp))
                    else Modifier.glassEdge(RoundedCornerShape(10.dp))
                )
        ) {
            // Sans vignette (ou lien cassé) : fond du logo, logo au milieu.
            val noPic: @Composable () -> Unit = { Box(Modifier.fillMaxSize()) {
                ArtBg(logo = c.icon, cat = p.cat, title = p.title)
                if (c.icon.isNotBlank()) {
                    AsyncImage(
                        model = c.icon, contentDescription = null, colorFilter = invFilter(c.invert),
                        modifier = Modifier.align(Alignment.Center).fillMaxSize(0.42f), contentScale = ContentScale.Fit
                    )
                }
            } }
            if (p.icon.isNotBlank()) ProgPic(p.icon, Modifier.fillMaxSize(), alt = noPic) else noPic()
            if (!f) Box(Modifier.fillMaxSize().background(Color(0x33000000)))
            if (w != null && w.second > 0L && w.first > 0L) {
                Box(Modifier.align(Alignment.BottomStart).fillMaxWidth().height(4.dp).background(Color(0x66000000))) {
                    Box(Modifier.fillMaxHeight().fillMaxWidth((w.first.toFloat() / w.second).coerceIn(0f, 1f)).background(Th.selPic))
                }
            }
        }
        Row(Modifier.padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            if (live) Text(tr("NOW") + "  ", color = Th.text, fontSize = 12.sp, fontWeight = FontWeight.Bold)
            else if (dayLabel.isNotEmpty()) Text(tr(dayLabel) + "  ", color = Th.sub, fontSize = 12.sp)
            Text(hm(p.start), color = if (f) Th.sel else Th.sub, fontSize = 12.sp, fontWeight = FontWeight.Bold)
        }
        Text(
            p.title.ifBlank { niceName(c.name) }, color = if (f) Th.text else Th.text.copy(alpha = 0.8f), fontSize = 13.sp, fontWeight = FontWeight.Bold,
            maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 1.dp)
        )
    }
}
