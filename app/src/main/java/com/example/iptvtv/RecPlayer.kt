@file:OptIn(UnstableApi::class)

package com.example.iptvtv

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.border
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import kotlin.math.cos
import kotlin.math.sin
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.*
import androidx.compose.material3.CircularProgressIndicator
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
import androidx.compose.ui.input.key.*
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.Tracks
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.ui.PlayerView
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import coil.compose.AsyncImage
import androidx.compose.ui.layout.ContentScale

private val RP_GOLD: Color get() = Th.sel

// Épisode suivant d'une série (rempli par la page des séries au lancement d'un épisode).
class UpNextInfo(val label: String, val title: String, val thumb: String, val go: () -> Unit)
object UpNext {
    private var forId = ""
    private var info: UpNextInfo? = null
    fun set(id: String, i: UpNextInfo?) { forId = id; info = i }
    fun get(id: String): UpNextInfo? = if (id == forId) info else null
}
// La carte « À suivre » apparaît pendant les dernières secondes (pas de repères de générique dans les flux IPTV).
private const val UP_WIN = 30_000L
// Compte à rebours de la carte (comme Netflix : court). Séries où « Watch credits » a été choisi : pas de compte à rebours.
private const val UP_CD = 25
private val RX_EP_LINE = Regex("^S\\d+ · E\\d+")

private fun clockTxt(ms: Long): String {
    val s = (ms / 1000L).coerceAtLeast(0L)
    val h = s / 3600
    val m = (s % 3600) / 60
    val sec = s % 60
    return if (h > 0) "%d:%02d:%02d".format(h, m, sec) else "%02d:%02d".format(m, sec)
}

// ---------------------------------------------------------------------------
// Lecteur dédié aux enregistrements : barre de progression, saut, vitesse, reprise, suivant
// ---------------------------------------------------------------------------
@Composable
fun RecPlayerScreen(main: ExoPlayer, rec: Rec?, recs: List<Rec>, onPick: (String) -> Unit, onBack: () -> Unit) {
    if (rec == null) {
        LaunchedEffect(Unit) { onBack() }
        return
    }
    val ctx = LocalContext.current
    val player = remember(rec.id) {
        ExoPlayer.Builder(ctx, PlayerPrefs.renderers(ctx))
            .setMediaSourceFactory(OneLine.gate(DefaultMediaSourceFactory(DefaultDataSource.Factory(ctx), RecTs.extractors(ctx))))
            .build()
    }
    // Un enregistrement prend la connexion (abonnement à une seule) : le film ou le replay se ferme, à la même place pour la reprise.
    DisposableEffect(player) {
        OneLine.join(player) {
            android.widget.Toast.makeText(ctx, tr("Stopped: a recording started"), android.widget.Toast.LENGTH_LONG).show()
            onBack()
        }
        onDispose { OneLine.leave(player); SleepTimer.leaveVideo() }
    }
    // La chaîne en direct s'arrête pendant la lecture de l'enregistrement et ne reprend pas à la sortie.
    LaunchedEffect(Unit) { try { main.stop() } catch (e: Exception) { } }
    var confirm by remember { mutableStateOf(false) }
    val contReq = remember { FocusRequester() }
    val audioReq = remember { FocusRequester() }
    var tracksOpen by remember { mutableStateOf(false) }
    var tracks by remember { mutableStateOf(Tracks.EMPTY) }
    // HDR : taille de la vidéo pour masquer la fine ligne colorée au bord de l'image (voir plus bas).
    var vsz by remember { mutableStateOf(androidx.media3.common.VideoSize.UNKNOWN) }
    var hdr by remember { mutableStateOf(false) }
    // Sous-titres « dans la bande noire » : affichés par notre propre vue, à la taille de l'écran (et non de l'image).
    var cues by remember { mutableStateOf<List<androidx.media3.common.text.Cue>>(emptyList()) }
    val okFired = remember { booleanArrayOf(true) }

    // Bouton Home de la télécommande : l'enregistrement se met en pause quand l'app passe en arrière-plan
    val lifeOwner = LocalLifecycleOwner.current
    DisposableEffect(lifeOwner, player) {
        val obs = LifecycleEventObserver { _, ev -> if (ev == Lifecycle.Event.ON_STOP) { try { player.pause() } catch (e: Exception) { } } }
        lifeOwner.lifecycle.addObserver(obs)
        onDispose { lifeOwner.lifecycle.removeObserver(obs) }
    }

    val list = remember(recs) {
        recs.filter { it.kind == "rec" && it.state == "done" && it.path.isNotBlank() }.sortedByDescending { it.start }
    }
    val idx = list.indexOfFirst { it.id == rec.id }
    val next = if (idx >= 0) list.getOrNull(idx + 1) else null
    val prev = if (idx > 0) list.getOrNull(idx - 1) else null

    // Film / épisode avec âge à montrer (comme Netflix) : l'âge d'abord, commandes et titre ensuite.
    val ageFirst = remember(rec.id) { rec.kind == "vod" && AgeNote.enabled(ctx) && RatingHint.get(rec.id) != null }
    var show by remember { mutableStateOf(!ageFirst) }
    var touch by remember { mutableStateOf(0) }
    var pos by remember { mutableStateOf(0L) }
    // ⏪ ⏩ / ← → : la position se déplace sur la barre pendant l'appui ; la vidéo ne saute qu'une fois, au relâché
    // (ou 0,45 s après le dernier pas) — plus de rechargements en rafale quand la touche est maintenue.
    var scrub by remember { mutableStateOf(-1L) }
    val scrubScope = rememberCoroutineScope()
    val scrubJob = remember { arrayOfNulls<kotlinx.coroutines.Job>(1) }
    // Coupure réseau pendant un film : jusqu'à 3 nouveaux essais, repris au même endroit, avant le message d'erreur.
    val vodRetries = remember { intArrayOf(0) }
    var dur by remember { mutableStateOf(0L) }
    var playing by remember { mutableStateOf(false) }
    var buffering by remember { mutableStateOf(true) }
    var err by remember { mutableStateOf("") }
    var speed by remember { mutableStateOf(1f) }
    var rootFocused by remember { mutableStateOf(false) }
    val root = remember { FocusRequester() }
    val btn = remember { FocusRequester() }
    val trimReq = remember { FocusRequester() }
    val ended = remember(rec.id) { booleanArrayOf(false) }
    var trimOpen by remember { mutableStateOf(false) }
    // Rognage non destructif : la lecture reste entre le début et la fin choisis, le fichier n'est pas modifié
    val trimNow by rememberUpdatedState(Pair(rec.trimIn, rec.trimOut))
    val vs = trimNow.first.coerceAtLeast(0L)
    val ve = if (trimNow.second > 0L && dur > 0L) minOf(trimNow.second, dur) else dur
    val vdur = (ve - vs).coerceAtLeast(0L)
    val vpos = (pos - vs).coerceIn(0L, vdur)
    val trimTopReq = remember { FocusRequester() }
    // À suivre (séries) : carte en bas à droite avec compte à rebours, enchaîne à la fin.
    val up = remember(rec.id) { UpNext.get(rec.id) }
    var upGone by remember(rec.id) { mutableStateOf(false) }     // Retour : ni carte ni enchaînement
    var upHide by remember(rec.id) { mutableStateOf(false) }     // « Watch credits » : carte cachée, l'épisode suivant démarre à la fin
    val upReq = remember { FocusRequester() }
    val upLeft = (vdur - vpos).coerceAtLeast(0L)
    // Épisodes d'une série : les pistes choisies (audio, sous-titres) sont reprises d'un épisode à l'autre.
    val trkKey = remember(rec.id) { if (rec.kind == "vod" && RX_EP_LINE.containsMatchIn(rec.chName)) "s:" + rec.title else "" }
    // Décalage audio : celui de la chaîne (replay, enregistrement), ou du film / de la série (VOD) ;
    // à la sortie, celui de la chaîne en direct revient.
    DisposableEffect(rec.id) {
        val ak = if (rec.kind != "vod" && rec.chId > 0) "ch_${rec.chId}" else if (trkKey.isNotEmpty()) "a_$trkKey" else "a_v:${rec.id}"
        val prev = AudioSync.use(ctx, ak)
        onDispose { AudioSync.use(ctx, prev) }
    }
    // --- Sous-titres OpenSubtitles (VOD seulement) ---
    val isVod = rec.kind == "vod"
    // Décalage gardé par film / série ; fichier choisi gardé par film / épisode.
    val subKey = remember(rec.id) { if (trkKey.isNotEmpty()) "a_$trkKey" else "a_v:${rec.id}" }
    val subSave = remember(rec.id) { "sub_" + rec.id }
    val extLabel = remember(rec.id) { mutableStateOf("") }
    val extSaved = remember(rec.id) { mutableStateOf("") }
    val subDelay = remember(rec.id) { mutableStateOf(SubSync.get(ctx, subKey)) }
    var extCues by remember(rec.id) { mutableStateOf<List<SrtCue>>(emptyList()) }
    val pvHold = remember { arrayOfNulls<PlayerView>(1) }
    val osQuery = remember(rec.id) {
        SubHint.get(rec.id) ?: run {
            val m = Regex("S(\\d+)\\s*·\\s*E(\\d+)").find(rec.chName)
            OsQuery("", m != null, m?.groupValues?.get(1)?.toIntOrNull() ?: 0, m?.groupValues?.get(2)?.toIntOrNull() ?: 0, rec.title, "")
        }
    }
    // --- Âge conseillé au lancement (comme Netflix) : en haut à gauche, ~1 s après le départ, 6 s, une fois par lecture ---
    val ageQ = remember(rec.id) { RatingHint.get(rec.id) }
    var ageTxt by remember(rec.id) { mutableStateOf<Pair<String, String>?>(null) }
    LaunchedEffect(rec.id) {
        if (isVod && ageQ != null && AgeNote.enabled(ctx)) ageTxt = try { AgeNote.load(ctx, ageQ) } catch (e: Exception) { if (e is kotlinx.coroutines.CancellationException) throw e; null }
        // Pas d'âge trouvé : les commandes (titre) s'affichent comme d'habitude.
        if (ageFirst && ageTxt == null) show = true
    }
    var ageShow by remember(rec.id) { mutableStateOf(false) }
    val ageDone = remember(rec.id) { booleanArrayOf(false) }
    // --- Skip intro / Skip recap (séries VOD, horaires communautaires IntroDB) ---
    val skipMode = remember(rec.id) { SkipIntro.mode(ctx) }
    var segs by remember(rec.id) { mutableStateOf<List<SkipSeg>>(emptyList()) }
    LaunchedEffect(rec.id) {
        if (isVod && skipMode != "off" && osQuery.tv)
            segs = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { try { SkipIntro.load(ctx, osQuery) } catch (e: Exception) { emptyList() } }
    }
    val skipDone = remember(rec.id) { mutableStateListOf<String>() }
    // Plage en cours (la pastille disparaît 1,5 s avant la fin de l'intro).
    val curSeg = if (segs.isEmpty()) null else segs.firstOrNull { it.kind !in skipDone && pos >= it.startMs && pos < it.endMs - 1500L }
    val skipReq = remember { FocusRequester() }
    var skipFocused by remember { mutableStateOf(false) }
    val skipDrain = remember { androidx.compose.animation.core.Animatable(1f) }
    val skipArmed = remember { booleanArrayOf(false) }
    var skipToast by remember { mutableStateOf("") }
    LaunchedEffect(curSeg?.kind) {
        if (curSeg != null) { skipDrain.snapTo(1f); skipDrain.animateTo(0f, androidx.compose.animation.core.tween(8000, easing = androidx.compose.animation.core.LinearEasing)) }
    }
    LaunchedEffect(skipToast) { if (skipToast.isNotEmpty()) { delay(2500); skipToast = "" } }
    fun extActivate(f: java.io.File, lang: String, release: String) {
        val list = OpenSubs.parseSrt(f)
        if (list.isEmpty()) return
        extCues = list
        extLabel.value = OpenSubs.langName(lang) + (if (release.isNotBlank()) " · $release" else "")
        extSaved.value = extLabel.value
        OpenSubs.setOff(ctx, subSave, false)
        // Pistes de sous-titres du fichier coupées pendant ce temps (pas deux sous-titres à la fois).
        try { player.trackSelectionParameters = player.trackSelectionParameters.buildUpon().setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true).build() } catch (e: Exception) { }
    }
    fun extOff() {
        extCues = emptyList(); extLabel.value = ""; cues = emptyList()
        try { pvHold[0]?.subtitleView?.setCues(emptyList()) } catch (e: Exception) { }
        // Le fichier téléchargé n'est plus oublié : il reste dans la liste des sous-titres, prêt à être repris.
        if (extSaved.value.isNotEmpty()) OpenSubs.setOff(ctx, subSave, true)
    }
    fun extRestore() {
        val sv = OpenSubs.savedFor(ctx, subSave) ?: return
        extActivate(sv.first, sv.second, sv.third)
    }
    // Déjà choisi pour ce titre : rechargé tout seul.
    LaunchedEffect(rec.id) {
        if (!isVod) return@LaunchedEffect
        val sv = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { OpenSubs.savedFor(ctx, subSave) }
        if (sv != null) {
            extSaved.value = OpenSubs.langName(sv.second) + (if (sv.third.isNotBlank()) " · ${sv.third}" else "")
            // Repris tout seul, sauf si on avait choisi une autre piste la dernière fois.
            if (!OpenSubs.isOff(ctx, subSave)) extActivate(sv.first, sv.second, sv.third)
        }
    }
    // Affichage : à chaque instant, la réplique qui couvre (position − décalage).
    LaunchedEffect(extCues, subDelay.value) {
        val list = extCues
        if (list.isEmpty()) return@LaunchedEffect
        var shown: SrtCue? = null
        var first = true
        while (true) {
            val t = player.currentPosition - subDelay.value
            var lo = 0; var hi = list.size - 1; var hit: SrtCue? = null
            while (lo <= hi) {
                val mid = (lo + hi) ushr 1
                val c = list[mid]
                if (t < c.start) hi = mid - 1 else if (t >= c.end) lo = mid + 1 else { hit = c; break }
            }
            if (first || hit !== shown) {
                first = false
                shown = hit
                val cl = if (hit == null) emptyList() else listOf(androidx.media3.common.text.Cue.Builder().setText(hit.text).build())
                cues = cl
                try { if (SubStyle.pos != 0) pvHold[0]?.subtitleView?.setCues(cl) } catch (e: Exception) { }
            }
            delay(100)
        }
    }
    val online = remember(rec.id) {
        if (!isVod) null else OnlineSubs(
            rec.title, extLabel, extSaved, { extRestore() }, subDelay,
            search = { l -> OpenSubs.search(ctx, osQuery, l) },
            pick = { r ->
                val f = OpenSubs.download(ctx, r, subSave)
                extActivate(f, r.lang, r.release)
            },
            off = { extOff() },
            setDelay = { ms -> subDelay.value = ms; SubSync.set(ctx, subKey, ms) }
        )
    }
    // Téléchargement automatique (réglage) : rien dans le fichier dans vos langues, et rien de choisi avant.
    val autoTried = remember(rec.id) { booleanArrayOf(false) }
    fun maybeAuto(t: Tracks) {
        if (!isVod || autoTried[0] || t.isEmpty || extLabel.value.isNotEmpty()) return
        autoTried[0] = true
        if (!PlayerPrefs.bool(ctx, "osauto", false) || !OpenSubs.ready(ctx)) return
        val want = OpenSubs.langs(ctx)
        val has = t.groups.any { g -> g.type == C.TRACK_TYPE_TEXT && (g.getTrackFormat(0).language ?: "").substringBefore('-') in want }
        if (has || OpenSubs.savedFor(ctx, subSave) != null) return
        scrubScope.launch {
            try {
                val r = OpenSubs.search(ctx, osQuery).firstOrNull { !it.machine } ?: return@launch
                val f = OpenSubs.download(ctx, r, subSave)
                extActivate(f, r.lang, r.release)
            } catch (e: Exception) { if (e is kotlinx.coroutines.CancellationException) throw e }
        }
    }
    // « Watch credits » gardé par série (sitcoms avec une scène après le générique) : la carte reste, sans compte à rebours.
    val upPrefs = remember { ctx.getSharedPreferences("up_credits", 0) }
    val creditsMode = remember(rec.id) { trkKey.isNotEmpty() && upPrefs.getBoolean(trkKey, false) }
    val upShow = up != null && !upGone && !upHide && !trimOpen && !confirm && !tracksOpen && err.isEmpty() && vdur > 120_000L &&
        (upLeft <= UP_WIN || ended[0])
    val upShowNow by rememberUpdatedState(upShow)
    var upCd by remember(rec.id) { mutableStateOf(UP_CD) }
    LaunchedEffect(upShow) {
        if (!upShow || creditsMode || up == null) return@LaunchedEffect
        val t0 = System.currentTimeMillis()
        while (true) {
            val left = UP_CD - ((System.currentTimeMillis() - t0) / 1000L).toInt()
            upCd = left.coerceAtLeast(0)
            if (left <= 0) { if (upShowNow) { upGone = true; if (!SleepTimer.videoEnd(ctx)) up.go() }; break }
            delay(250)
        }
    }
    val trkDone = remember(rec.id) { booleanArrayOf(false) }

    fun poke() { show = true; touch++ }
    fun scrubCommit() {
        scrubJob[0]?.cancel()
        val t = scrub
        if (t >= 0L) { scrub = -1L; player.seekTo(t) }
    }
    fun seekBy(d: Long) {
        // Mode découpe : on se déplace dans tout l'enregistrement (pas seulement la plage gardée).
        val lo = if (trimOpen) 0L else vs
        val hi = if (dur > 0) ((if (trimOpen) dur else ve) - 500L).coerceAtLeast(lo) else Long.MAX_VALUE
        val t = ((if (scrub >= 0L) scrub else player.currentPosition) + d).coerceIn(lo, hi)
        scrub = t; pos = t
        scrubJob[0]?.cancel()
        scrubJob[0] = scrubScope.launch { delay(450); scrubCommit() }
        poke()
    }
    fun toggle() {
        if (ended[0]) { ended[0] = false; player.seekTo(vs); player.play() }
        else if (player.isPlaying) player.pause() else player.play()
        poke()
    }
    // Passe l'intro / le résumé : saut à la fin de la plage ; la sélection revient sur l'image si elle était sur la pastille.
    fun skipNow(sg: SkipSeg) {
        skipDone.add(sg.kind)
        scrub = -1L
        try { player.seekTo(sg.endMs) } catch (e: Exception) { }
        pos = sg.endMs
        if (skipFocused) try { root.requestFocus() } catch (e: Exception) { }
    }
    // Réglage « Skip automatically » : passe tout seul, avec un petit message (comme l'option de Plex).
    LaunchedEffect(curSeg?.kind) {
        val sg = curSeg
        if (sg != null && skipMode == "auto") { skipNow(sg); skipToast = tr(if (sg.kind == "recap") "Recap skipped" else "Intro skipped") }
    }

    // Chargement, reprise et suivi de la position
    LaunchedEffect(rec.id) {
        player.addListener(object : Player.Listener {
            override fun onPlayerError(error: PlaybackException) {
                if ((rec.kind == "vod" || rec.kind == "catchup") && vodRetries[0] < 3) {
                    // Nouvel essai discret, au même endroit (1 s, puis 3 s).
                    val at = player.currentPosition
                    val wait = if (vodRetries[0] == 0) 1000L else 3000L
                    vodRetries[0]++
                    scrubScope.launch {
                        delay(wait)
                        try { player.prepare(); if (at > 0L) player.seekTo(at); player.playWhenReady = true } catch (e: Exception) { }
                    }
                    return
                }
                err = if (rec.kind == "vod") "This movie can't be played." else "This recording can't be played."
                show = true
            }
            override fun onTracksChanged(t: Tracks) {
                tracks = t; hdr = isHdr(player)
                if (!trkDone[0] && trkKey.isNotEmpty() && !t.isEmpty) { trkDone[0] = true; TrackMem.apply(ctx, trkKey, player, t) }
                // Sous-titre OpenSubtitles en cours : les pistes du fichier restent coupées ; sinon, éventuel téléchargement auto.
                if (extLabel.value.isNotEmpty()) {
                    if (!player.trackSelectionParameters.disabledTrackTypes.contains(C.TRACK_TYPE_TEXT))
                        try { player.trackSelectionParameters = player.trackSelectionParameters.buildUpon().setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true).build() } catch (e: Exception) { }
                } else maybeAuto(t)
            }
            override fun onVideoSizeChanged(s: androidx.media3.common.VideoSize) { vsz = s; hdr = isHdr(player) }
            override fun onCues(cueGroup: androidx.media3.common.text.CueGroup) { if (extLabel.value.isEmpty()) cues = cueGroup.cues }
            override fun onPlaybackStateChanged(state: Int) {
                buffering = state == Player.STATE_BUFFERING
                if (state == Player.STATE_READY) vodRetries[0] = 0
                if (state == Player.STATE_ENDED) {
                    ended[0] = true
                    val d = if (player.duration > 0) player.duration else 0L
                    if (d > 0) Watch.set(ctx, rec.id, d, d)
                    // Série : l'épisode suivant démarre (sauf si « Watch credits » a été choisi) ; sinon les commandes s'affichent.
                    val nx = UpNext.get(rec.id)
                    if (SleepTimer.videoEnd(ctx)) show = true
                    else if (nx != null && !upGone) nx.go() else show = true
                }
            }
        })
        player.setMediaItem(MediaItem.fromUri(rec.path))
        player.prepare()
        val saved = Watch.get(ctx, rec.id)
        val tvs0 = trimNow.first.coerceAtLeast(0L)
        if (saved != null && saved.first > 5000L && saved.second > 0 && saved.first < saved.second * 0.95) {
            player.seekTo(saved.first + tvs0)
        } else if (tvs0 > 0L) {
            player.seekTo(tvs0)
        }
        player.playWhenReady = true
        var n = 0
        while (true) {
            pos = if (scrub >= 0L) scrub else player.currentPosition
            val d = player.duration
            dur = if (d != C.TIME_UNSET && d > 0) d else (rec.stop - rec.start).coerceAtLeast(0L)
            playing = player.isPlaying
            val tvs = trimNow.first.coerceAtLeast(0L)
            val tve = if (trimNow.second > 0L && dur > 0L) minOf(trimNow.second, dur) else dur
            // Fin de la plage choisie : comme une fin normale
            if (!trimOpen && trimNow.second > 0L && tve > 0L && pos >= tve - 300L && !ended[0]) {
                ended[0] = true
                player.pause()
                Watch.set(ctx, rec.id, tve - tvs, tve - tvs)
                show = true
                SleepTimer.videoEnd(ctx)
            }
            if (!trimOpen && tvs > 0L && pos < tvs - 1000L && !ended[0]) player.seekTo(tvs)
            n++
            if (n % 10 == 0 && (pos - tvs) > 5000L && (tve - tvs) > 0L && !ended[0]) Watch.set(ctx, rec.id, pos - tvs, tve - tvs)
            delay(400)
        }
    }
    DisposableEffect(rec.id) {
        onDispose {
            try {
                val p = player.currentPosition
                val d = player.duration
                val tvs = trimNow.first.coerceAtLeast(0L)
                val tve = if (trimNow.second > 0L && d > 0) minOf(trimNow.second, d) else d
                if (p - tvs > 5000L && d > 0 && !ended[0]) Watch.set(ctx, rec.id, p - tvs, (tve - tvs).coerceAtLeast(1L))
                player.release()
            } catch (e: Exception) { }
        }
    }
    // Les commandes se cachent d'elles-mêmes pendant la lecture
    LaunchedEffect(show, touch, playing, confirm, tracksOpen, trimOpen) {
        if (show && playing && !confirm && !tracksOpen && !trimOpen) {
            delay(4500)
            show = false
            if (!upShowNow) try { root.requestFocus() } catch (e: Exception) { }
        }
    }
    // La carte apparaît : le bouton « Next episode » prend la sélection (OK = épisode suivant, comme Netflix).
    LaunchedEffect(upShow) {
        if (upShow) { delay(60); try { upReq.requestFocus() } catch (e: Exception) { } }
        else if (up != null && !rootFocused && !show && !tracksOpen && !trimOpen && !confirm) try { root.requestFocus() } catch (e: Exception) { }
    }
    LaunchedEffect(Unit) {
        delay(150)
        try { root.requestFocus() } catch (e: Exception) { }
    }
    // Âge : attend que l'image joue et que les commandes soient fermées, puis 1 s ; reste 6 s (séparé, pour ne pas rester affiché).
    LaunchedEffect(ageTxt, playing, show, tracksOpen, buffering) {
        if (ageTxt != null && !ageDone[0] && playing && !buffering && !show && !tracksOpen) { delay(1000); ageDone[0] = true; ageShow = true }
    }
    // Après l'âge : le titre et les commandes apparaissent un moment (puis se cachent d'eux-mêmes).
    LaunchedEffect(ageShow) { if (ageShow) { delay(6000); ageShow = false; if (ageFirst) { delay(450); if (!show) poke() } } }
    // La lecture se met en pause pendant le choix des points de rognage
    val resumeTrim = remember { booleanArrayOf(false) }
    LaunchedEffect(trimOpen) {
        if (trimOpen) { resumeTrim[0] = player.isPlaying; player.pause() }
        else if (resumeTrim[0]) { resumeTrim[0] = false; if (!ended[0]) player.play() }
    }
    LaunchedEffect(confirm, tracksOpen, trimOpen) {
        delay(80)
        try { if (confirm) contReq.requestFocus() else if (trimOpen) trimReq.requestFocus() else if (!tracksOpen) root.requestFocus() } catch (e: Exception) { }
    }
    // Retour : commandes affichées → elles se cachent ; sinon on quitte (sans question).
    val backAt = remember { longArrayOf(0L) }
    // Retour : commandes affichées → elles se cachent ; image seule → demande d'arrêt.
    fun backKey() {
        when {
            trimOpen && !confirm -> trimOpen = false
            confirm -> confirm = false
            upShow -> { upGone = true; try { root.requestFocus() } catch (e: Exception) { } }   // Retour = regarder le générique
            // Pastille Skip intro / recap à l'écran (commandes cachées) : Retour la fait disparaître (on regarde l'intro), sans quitter.
            !show && curSeg != null && skipMode == "button" && !tracksOpen -> { skipDone.add(curSeg.kind); try { root.requestFocus() } catch (e: Exception) { } }
            show && !tracksOpen -> { show = false; try { root.requestFocus() } catch (e: Exception) { } }
            else -> onBack()   // image seule : on quitte directement (la position est gardée)
        }
    }
    BackHandler {
        // Ignore un second appui reçu quasi en même temps (doublon de la télécommande)
        val now = System.currentTimeMillis()
        if (now - backAt[0] > 300L) { backAt[0] = now; backKey() }
    }
    fun cycleSpeed() {
        val opts = listOf(1f, 1.25f, 1.5f, 2f)
        speed = opts[(opts.indexOf(speed).coerceAtLeast(0) + 1) % opts.size]
        player.setPlaybackSpeed(speed)
        poke()
    }

    val df = remember { SimpleDateFormat("EEE d MMM · HH:mm", Lang.loc) }
    val hm = remember { SimpleDateFormat("HH:mm", Locale.ENGLISH) }
    Box(
        Modifier.fillMaxSize().background(Color.Black)
            .focusRequester(root)
            .onFocusChanged { rootFocused = it.isFocused }
            .focusable()
            .onPreviewKeyEvent { ev ->
                // Pastille de décalage (audio / sous-titres) ouverte : elle prend toutes les touches.
                if (DelayPill.kind.isNotEmpty()) return@onPreviewKeyEvent DelayPill.key(ev)
                // Retour : géré ici (avant le système) pour que la fenêtre se ferme au premier appui,
                // sans que le focus soit simplement retiré du bouton
                if (ev.key == Key.Back) {
                    if (ev.type == KeyEventType.KeyDown && ev.nativeKeyEvent.repeatCount == 0) {
                        val now = System.currentTimeMillis()
                        // Mode découpe : Retour le quitte (pas de demande d'arrêt).
                        if (now - backAt[0] > 300L) { backAt[0] = now; backKey() }
                    }
                    return@onPreviewKeyEvent true
                }
                // Skip intro, commandes cachées : la pastille est choisie d'office, OK passe l'intro / le résumé
                // (au relâché, pour ne pas lancer en même temps les options de l'appui long ni la pause).
                if (ev.key == Key.DirectionCenter || ev.key == Key.Enter || ev.key == Key.NumPadEnter) {
                    val skipOn = curSeg != null && skipMode == "button" && !show && rootFocused && !confirm && !tracksOpen && !trimOpen && !upShow
                    if (ev.type == KeyEventType.KeyDown && skipOn) {
                        if (ev.nativeKeyEvent.repeatCount == 0) skipArmed[0] = true
                        return@onPreviewKeyEvent true
                    }
                    if (ev.type == KeyEventType.KeyUp && skipArmed[0]) {
                        skipArmed[0] = false
                        curSeg?.let { skipNow(it) }
                        return@onPreviewKeyEvent true
                    }
                }
                // OK maintenu = options audio / sous-titres (la vitesse est dans la rangée de boutons)
                if (!confirm && rootFocused && !tracksOpen && !trimOpen) {
                    if (ev.key == Key.DirectionCenter || ev.key == Key.Enter || ev.key == Key.NumPadEnter) {
                        return@onPreviewKeyEvent okLong(ev, okFired, { toggle() }, { tracksOpen = true })   // OK maintenu = options (audio / sous-titres), comme ailleurs
                    }
                }
                // Relâché de ⏪ ⏩ / ← → : la vidéo va à la position choisie.
                if (ev.type == KeyEventType.KeyUp && scrub >= 0L &&
                    (ev.key == Key.MediaRewind || ev.key == Key.MediaFastForward || ev.key == Key.DirectionLeft || ev.key == Key.DirectionRight)) {
                    scrubCommit(); return@onPreviewKeyEvent true
                }
                if (confirm || ev.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                val rep = ev.nativeKeyEvent.repeatCount
                val step = if (rep > 10) 60_000L else if (rep > 3) 30_000L else 10_000L
                when (ev.key) {
                    // Touches média de la télécommande : actives quel que soit le bouton sélectionné
                    Key.MediaRewind -> { seekBy(-step); true }
                    Key.MediaFastForward -> { seekBy(step); true }
                    Key.MediaPlayPause -> { if (rep == 0) toggle(); true }
                    Key.MediaPlay -> { if (!player.isPlaying) toggle(); true }
                    Key.MediaPause -> { if (player.isPlaying) toggle(); true }
                    Key.MediaStop -> { onBack(); true }
                    Key.MediaNext, Key.ChannelUp -> { if (rep == 0) next?.let { onPick(it.id) }; true }
                    Key.MediaPrevious, Key.ChannelDown -> { if (rep == 0) prev?.let { onPick(it.id) }; true }
                    else -> {
                        if (!rootFocused) return@onPreviewKeyEvent false
                        when (ev.key) {
                            Key.DirectionLeft -> { seekBy(-step); true }
                            Key.DirectionRight -> { seekBy(step); true }
                            Key.DirectionCenter, Key.Enter, Key.NumPadEnter -> { if (rep == 0) toggle(); true }
                            // Haut : plus de rangée au-dessus de la barre (audio et découpe sont dans la rangée du bas).
                            // Haut : le bouton Trim à côté du titre (enregistrements seulement).
                            Key.DirectionUp -> {
                                // Commandes affichées : Haut depuis la barre atteint la pastille Skip intro (au-dessus, à droite).
                                if (show && !trimOpen && curSeg != null && skipMode == "button") { try { skipReq.requestFocus() } catch (e: Exception) { } }
                                else if (show && !trimOpen && rec.kind == "rec") { try { trimTopReq.requestFocus() } catch (e: Exception) { } }
                                poke(); true
                            }
                            Key.DirectionDown -> {
                                if (show) { try { (if (trimOpen) trimReq else btn).requestFocus() } catch (e: Exception) { } } else poke()
                                true
                            }
                            else -> false
                        }
                    }
                }
            }
    ) {
        // Zoom / Fill : la zone vidéo est agrandie au-delà de l'écran (centrée).
        BoxWithConstraints(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        AndroidView(
            factory = {
                PlayerView(it).apply {
                    useController = false
                    isFocusable = false
                    this.player = player
                    pvHold[0] = this
                    setErrorMessageProvider { _ -> android.util.Pair(0, "") }
                }
            },
            update = {
                it.player = player; it.resizeMode = PicMode.resize(PicMode.rec); SubStyle.apply(it)
                // Sous-titres dans la bande noire : ceux du lecteur (collés à l'image) sont cachés.
                it.subtitleView?.visibility = if (SubStyle.pos == 0) android.view.View.GONE else android.view.View.VISIBLE
            },
            modifier = Modifier.requiredSize(maxWidth * PicMode.scaleX(PicMode.rec), maxHeight * PicMode.scaleY(PicMode.rec))
        )
        // HDR sur la Shield : le bord de l'image (pixels de remplissage du fichier) est parfois affiché en une fine ligne
        // jaune / verte contre les bandes noires. On recouvre 3 pixels sur chaque bord de l'image : invisible, et la ligne disparaît.
        // Toujours appliqué (pas seulement si le fichier se dit HDR : certains Dolby Vision / HDR10+ ne l'annoncent pas).
        if (vsz.width > 0 && vsz.height > 0) {
            val bw = maxWidth * PicMode.scaleX(PicMode.rec)
            val bh = maxHeight * PicMode.scaleY(PicMode.rec)
            val a = vsz.width * vsz.pixelWidthHeightRatio / vsz.height
            val (rw, rh) = if (PicMode.rec == 2) Pair(bw, bh) else if (a > bw / bh) Pair(bw, bw / a) else Pair(bh * a, bh)
            val m = with(androidx.compose.ui.platform.LocalDensity.current) { (if (hdr) 5 else 3).toDp() }
            Box(Modifier.requiredSize(rw, rh)) {
                Box(Modifier.align(Alignment.TopCenter).fillMaxWidth().height(m).background(Color.Black))
                Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(m).background(Color.Black))
                Box(Modifier.align(Alignment.CenterStart).fillMaxHeight().width(m).background(Color.Black))
                Box(Modifier.align(Alignment.CenterEnd).fillMaxHeight().width(m).background(Color.Black))
            }
        }
        }
        // Sous-titres sur toute la hauteur de l'écran : en bas de l'écran, donc dans la bande noire des films larges.
        if (SubStyle.pos == 0) AndroidView(
            factory = { androidx.media3.ui.SubtitleView(it) },
            // 0.85 : la vue fait tout l'écran, pas seulement l'image.
            update = { sv -> SubStyle.size; SubStyle.bg; SubStyle.applyTo(sv, 0.85f); sv.setCues(cues) },
            modifier = Modifier.fillMaxSize()
        )
        if (buffering && err.isEmpty()) {
            CircularProgressIndicator(Modifier.align(Alignment.Center).size(40.dp), color = RP_GOLD, strokeWidth = 3.dp)
        }
        if (err.isNotEmpty()) {
            Text(tr(err), color = Th.text, fontSize = 18.sp, modifier = Modifier.align(Alignment.Center))
        }
        // Le panneau audio / sous-titres cache les commandes (comme Netflix) : plus de textes qui se chevauchent.
        if ((show || trimOpen) && !tracksOpen) {
            // En-tête : titre et chaîne
            // Fondu en haut (comme celui du bas) + picon de la chaîne devant le titre : lisible, et ne se confond plus avec l'image.
            Row(
                Modifier.align(Alignment.TopStart).fillMaxWidth()
                    .background(Brush.verticalGradient(0f to Th.bgBottom.copy(alpha = 0.92f), 0.55f to Th.bgBottom.copy(alpha = 0.55f), 1f to Color.Transparent))
                    .padding(start = 48.dp, end = 48.dp, top = 24.dp, bottom = 64.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (rec.logo.isNotBlank()) {
                    ShadowLogo(rec.logo, InvLogos.of(rec), Modifier.size(60.dp, 38.dp), halo = false)
                    Spacer(Modifier.width(14.dp))
                }
                Column(Modifier.weight(1f)) {
                    // Film : le logo du titre (TMDB) s'il existe, sinon le texte.
                    if (rec.kind == "vod" && rec.note.startsWith("http")) TitleOrLogo(rec.title, rec.note, true, 44.dp, 0.5f)
                    else Text(rec.title, color = Th.text, fontSize = 24.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    // Comme Netflix : film = le titre seul ; épisode = « S1 · E3 · titre de l'épisode » sous le logo.
                    val isEp = rec.kind == "vod" && RX_EP_LINE.containsMatchIn(rec.chName)
                    if (rec.kind != "vod" || isEp) Text(
                        (if (rec.kind == "vod") rec.chName else niceName(rec.chName) + " · " + df.format(Date(rec.start))) + (if (rec.trimIn > 0L || rec.trimOut > 0L) " · " + tr("Trimmed") else ""), color = Th.sub, fontSize = 13.sp,
                        // Un vrai espace sous le logo du film (sinon le texte le touche).
                        modifier = Modifier.padding(top = if (rec.kind == "vod" && rec.note.startsWith("http")) 10.dp else 2.dp)
                    )
                }
                // Découpe : une action d'édition, à part des commandes de lecture (pas en Replay : rien n'y serait gardé).
                if (rec.kind == "rec" && !trimOpen) {
                    Box(
                        Modifier.onPreviewKeyEvent { ev ->
                            if (ev.type != KeyEventType.KeyDown) false
                            else when (ev.key) {
                                Key.DirectionDown -> { try { root.requestFocus() } catch (e: Exception) { }; poke(); true }
                                Key.DirectionLeft, Key.DirectionRight, Key.DirectionUp -> { poke(); true }
                                else -> { touch++; false }
                            }
                        }
                    ) { RpPill("Trim", trimTopReq, icon = 9) { trimOpen = true; poke() } }
                }
            }
            // Bas : barre de progression et boutons
            Column(
                Modifier.align(Alignment.BottomStart).fillMaxWidth()
                    .background(Brush.verticalGradient(0f to Color.Transparent, 0.45f to Th.ovMid, 1f to Th.ovEnd))
                    .padding(start = 48.dp, end = 48.dp, top = 40.dp, bottom = 8.dp)
            ) {
                if (trimOpen) {
                    // Mode découpe : une ligne d'état au-dessus de la barre.
                    Text(
                        tr("Trim") + "  ·  " + tr("Start") + " " + clockTxt(vs) + "  ·  " + tr("End") + " " + clockTxt(ve) + "  ·  " + tr("the file is not changed"),
                        color = Th.sub, fontSize = 13.sp, modifier = Modifier.padding(bottom = 8.dp)
                    )
                }
                if (!trimOpen) {
                // Heure de fin au-dessus de la barre, à droite (comme Apple TV) ; le temps restant reste sous la barre.
                if (vdur > 0L) {
                    val endAt = System.currentTimeMillis() + ((vdur - vpos).coerceAtLeast(0L) / speed).toLong()
                    Text(
                        tr("Ends at " + hm.format(Date(endAt))), color = Th.sub, fontSize = 13.sp,
                        modifier = Modifier.align(Alignment.End).padding(bottom = 4.dp)
                    )
                }
                val frac = if (vdur > 0) (vpos.toFloat() / vdur).coerceIn(0f, 1f) else 0f
                if (Th.atelier) HandLine(frac, Modifier.fillMaxWidth().height(16.dp), hot = rootFocused)
                else BoxWithConstraints(Modifier.fillMaxWidth().height(16.dp)) {
                    Box(Modifier.align(Alignment.CenterStart).fillMaxWidth().height(5.dp).clip(RoundedCornerShape(3.dp)).background(Th.barTrack))
                    Box(Modifier.align(Alignment.CenterStart).fillMaxWidth(frac).height(5.dp).clip(RoundedCornerShape(3.dp)).background(RP_GOLD))
                    Box(
                        Modifier.align(Alignment.CenterStart).offset(x = (maxWidth * frac) - 7.dp).size(14.dp)
                            .clip(Round).background(if (rootFocused) Th.w else RP_GOLD)
                    )
                }
                Row(Modifier.fillMaxWidth().padding(top = 4.dp)) {
                    Text(clockTxt(vpos), color = Th.text, fontSize = 13.sp, fontWeight = FontWeight.Medium)
                    Spacer(Modifier.weight(1f))
                    // Comme Plex : écoulé à gauche ; à droite le temps restant et l'heure de fin (vitesse comprise).
                    val remain = (vdur - vpos).coerceAtLeast(0L)
                    if (vdur > 0L) Text("-" + clockTxt(remain), color = Th.text, fontSize = 13.sp, fontWeight = FontWeight.Medium)
                }
                } else {
                    // Tout l'enregistrement : la plage gardée est vive, les parties coupées sont atténuées, [ et ] marquent début et fin.
                    val total = dur.coerceAtLeast(1L)
                    val fs = (vs.toFloat() / total).coerceIn(0f, 1f)
                    val fe = (ve.toFloat() / total).coerceIn(0f, 1f)
                    val fp = (pos.toFloat() / total).coerceIn(0f, 1f)
                    BoxWithConstraints(Modifier.fillMaxWidth().height(22.dp)) {
                        val w = maxWidth
                        Box(Modifier.align(Alignment.CenterStart).fillMaxWidth().height(5.dp).clip(RoundedCornerShape(3.dp)).background(Th.barTrack))
                        Box(Modifier.align(Alignment.CenterStart).offset(x = w * fs).width(w * (fe - fs).coerceAtLeast(0f)).height(5.dp).background(RP_GOLD))
                        // Crochets de début et de fin
                        for ((f0, left) in listOf(fs to true, fe to false)) {
                            Box(
                                Modifier.align(Alignment.CenterStart).offset(x = w * f0 - (if (left) 0.dp else 8.dp)).size(8.dp, 20.dp)
                            ) {
                                Box(Modifier.align(if (left) Alignment.CenterStart else Alignment.CenterEnd).width(3.dp).fillMaxHeight().background(Th.text))
                                Box(Modifier.align(if (left) Alignment.TopStart else Alignment.TopEnd).width(8.dp).height(3.dp).background(Th.text))
                                Box(Modifier.align(if (left) Alignment.BottomStart else Alignment.BottomEnd).width(8.dp).height(3.dp).background(Th.text))
                            }
                        }
                        Box(
                            Modifier.align(Alignment.CenterStart).offset(x = (w * fp) - 7.dp).size(14.dp)
                                .clip(Round).background(if (rootFocused) Th.w else RP_GOLD)
                        )
                    }
                    Row(Modifier.fillMaxWidth().padding(top = 4.dp)) {
                        Text(clockTxt(pos), color = Th.text, fontSize = 13.sp, fontWeight = FontWeight.Medium)
                        Spacer(Modifier.weight(1f))
                        Text(clockTxt(dur), color = Th.sub, fontSize = 13.sp)
                    }
                }
                if (trimOpen) {
                    // Rangée de découpe : petites pastilles, la vidéo reste visible au-dessus.
                    val trimmed = rec.trimIn > 0L || rec.trimOut > 0L
                    Row(
                        Modifier.fillMaxWidth().padding(top = 8.dp, bottom = 4.dp)
                            .onPreviewKeyEvent { ev ->
                                if (ev.type == KeyEventType.KeyDown && ev.key == Key.DirectionUp) {
                                    try { root.requestFocus() } catch (e: Exception) { }
                                    true
                                } else false
                            },
                        horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.CenterHorizontally),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        RpPill("Set start", trimReq) {
                            val cur = player.currentPosition
                            val out = if (rec.trimOut in 1L..(cur + 1000L)) 0L else rec.trimOut
                            Dvr.update(ctx, rec.id) { it.copy(trimIn = cur, trimOut = out) }
                        }
                        RpPill("Set end", null) {
                            val cur = player.currentPosition
                            if (cur > vs + 1000L) Dvr.update(ctx, rec.id) { it.copy(trimOut = cur) }
                        }
                        if (trimmed) RpPill("Clear", null) { Dvr.update(ctx, rec.id) { it.copy(trimIn = 0L, trimOut = 0L) } }
                        RpPill("Done", null) {
                            trimOpen = false
                            // Retour au début de la plage gardée si on est en dehors.
                            val p0 = player.currentPosition
                            if (p0 < vs || p0 > ve) player.seekTo(vs)
                        }
                    }
                } else
                Row(
                    Modifier.fillMaxWidth().padding(top = 4.dp)
                        .onPreviewKeyEvent { ev ->
                            if (ev.type == KeyEventType.KeyDown && ev.key == Key.DirectionUp) {
                                try { root.requestFocus() } catch (e: Exception) { }
                                poke(); true
                            } else {
                                if (ev.type == KeyEventType.KeyDown) touch++
                                false
                            }
                        },
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    // Bouton lecture exactement au centre, 2 sauts de chaque côté.
                    // À gauche : audio / sous-titres et vitesse ; à droite : découpe et suivant.
                    // 2 boutons de chaque côté : [Audio] [−10]  ▶  [+10] [Vitesse]
                    // (Gauche / Droite maintenus sur la barre accélèrent déjà les sauts à 30 s puis 60 s.)
                    Row(Modifier.weight(1f), horizontalArrangement = Arrangement.End, verticalAlignment = Alignment.CenterVertically) {
                        RpBtn(10, "", audioReq) { tracksOpen = true; poke() }
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        RpBtn(0, "10") { seekBy(-10_000L) }
                        RpBtn(if (playing) 3 else 2, "", btn, big = true) { toggle() }
                        RpBtn(1, "10") { seekBy(10_000L) }
                    }
                    Row(Modifier.weight(1f), horizontalArrangement = Arrangement.Start, verticalAlignment = Alignment.CenterVertically) {
                        RpBtn(6, (if (speed == speed.toInt().toFloat()) "${speed.toInt()}" else "$speed") + "x") { cycleSpeed() }
                    }
                }
            }
        }
        if (upShow && up != null) {
            // « À suivre » compact (comme Netflix) : petite image à gauche, titre à droite, deux boutons de même hauteur.
            // Le bouton « Next episode » se remplit en doré pendant le compte à rebours.
            val secs = upCd
            // Plus de remplissage doré : le compte à rebours reste écrit sur le bouton (« Next episode · 8 »).
            val fill = -1f
            Column(
                Modifier.align(Alignment.BottomEnd).padding(end = 40.dp, bottom = if (show) 140.dp else 36.dp)
                    .width(340.dp).clip(RoundedCornerShape(12.dp)).background(Th.guideBg.copy(alpha = 0.92f))
                    .softEdge(RoundedCornerShape(12.dp), Th.selLine.copy(alpha = 0.6f))
                    .padding(10.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(112.dp, 63.dp).clip(RoundedCornerShape(7.dp)).background(Color(0xFF111418))) {
                        if (up.thumb.isNotBlank()) ProgPic(up.thumb, Modifier.fillMaxSize())
                    }
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(tr("UP NEXT"), color = RP_GOLD, fontSize = 10.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.sp)
                        Text(up.label, color = Th.text, fontSize = 14.sp, fontWeight = FontWeight.Bold, maxLines = 1, modifier = Modifier.padding(top = 2.dp))
                        if (up.title.isNotBlank()) Text(up.title, color = Th.sub, fontSize = 12.sp, maxLines = 2, lineHeight = 15.sp, overflow = TextOverflow.Ellipsis)
                    }
                }
                Row(Modifier.padding(top = 10.dp).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    UpBtn(if (ended[0] || creditsMode) "Next episode" else "Next episode · $secs", fill, upReq, Modifier.weight(1f)) {
                        // Série « avec générique » où l'on passe quand même à la suite : on revient au compte à rebours court.
                        if (creditsMode) upPrefs.edit().remove(trkKey).apply()
                        upGone = true; up.go()
                    }
                    UpBtn("Watch credits", -1f, null, Modifier.weight(1f)) {
                        if (trkKey.isNotEmpty()) upPrefs.edit().putBoolean(trkKey, true).apply()
                        upHide = true; try { root.requestFocus() } catch (e: Exception) { }
                    }
                }
            }
        }
        // Âge conseillé : en haut à gauche, caché dès que les commandes ou un panneau s'ouvrent (pas de chevauchement avec le titre).
        ageTxt?.let { t ->
            AgeNoteView(t.first, t.second, ageShow && !show && !tracksOpen && !trimOpen && !confirm && DelayPill.kind.isEmpty(),
                Modifier.align(Alignment.TopStart).padding(start = 56.dp, top = 52.dp))
        }
        // Skip intro / Skip recap : en bas à droite (comme Netflix) ; commandes affichées : au-dessus de la barre, non choisie
        // (OK reste aux commandes ; Haut depuis la barre la choisit, Bas revient).
        if (curSeg != null && skipMode == "button" && !tracksOpen && !trimOpen && !confirm && !upShow && DelayPill.kind.isEmpty() && err.isEmpty()) {
            val sg = curSeg
            Box(
                Modifier.align(Alignment.BottomEnd).padding(end = 48.dp, bottom = if (show) 150.dp else 48.dp)
                    .onPreviewKeyEvent { ev ->
                        if (ev.type != KeyEventType.KeyDown) false
                        else when (ev.key) {
                            Key.DirectionDown -> { try { root.requestFocus() } catch (e: Exception) { }; poke(); true }
                            Key.DirectionUp, Key.DirectionLeft, Key.DirectionRight -> { poke(); true }
                            else -> { touch++; false }
                        }
                    }
            ) {
                SkipPill(
                    tr(if (sg.kind == "recap") "Skip recap" else "Skip intro"),
                    selected = skipFocused || (!show && rootFocused),
                    canQuiet = !show,
                    drainOf = { skipDrain.value },
                    req = skipReq, onFocus = { skipFocused = it }, onClick = { skipNow(sg) }
                )
            }
        }
        if (skipToast.isNotEmpty()) {
            Text(
                skipToast, color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.Medium,
                modifier = Modifier.align(Alignment.BottomEnd).padding(end = 48.dp, bottom = if (show) 150.dp else 48.dp)
                    .clip(RoundedCornerShape(50)).background(Th.dusk(Color(0xA6141414))).padding(horizontal = 16.dp, vertical = 8.dp)
            )
        }
        // Pastille de décalage : les commandes du lecteur se cachent (comme Kodi / VLC), seuls l'image et les sous-titres restent.
        LaunchedEffect(DelayPill.kind) { if (DelayPill.kind.isNotEmpty()) { show = false } }
        DelayPillView(Modifier.align(Alignment.BottomCenter).padding(bottom = 170.dp))
        if (tracksOpen) TracksDialog(tracks, player, PicMode.rec, { PicMode.rec = it }, onPicked = { ty, g -> TrackMem.save(ctx, trkKey, ty, g) }, online = online) { tracksOpen = false }
        if (confirm) {
            // Même transparence que la boîte "Exit the app?" : pas de voile sur l'image.
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Column(
                    Modifier.clip(RoundedCornerShape(12.dp)).background(Th.guideBg).softEdge(RoundedCornerShape(12.dp), Th.selLine).padding(horizontal = 24.dp, vertical = 16.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text(tr("Stop playing?"), color = Th.text, fontSize = 16.sp, fontWeight = FontWeight.Bold)
                    Text(rec.title, color = Th.sub, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 2.dp, bottom = 12.dp).widthIn(max = 260.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        RpPill("Continue watching", contReq) { confirm = false }
                        RpPill("Stop", null) { onBack() }
                    }
                }
            }
        }
    }
}

@Composable
private fun RpPill(label: String, req: FocusRequester?, icon: Int = -1, onClick: () -> Unit) {
    var f by remember { mutableStateOf(false) }
    Box(
        Modifier
            .then(if (req != null) Modifier.focusRequester(req) else Modifier)
            .onFocusChanged { f = it.isFocused }
            .clip(buttonSh(18.dp))
            .background(if (f) pillFill() else Th.w(0x22)).cloth(f, true)
            .then(if (f) Modifier.glassFrame(buttonSh(18.dp), width = 2.dp) else if (Th.atelier) Modifier.pencilEdge(buttonSh(18.dp), 1f) else Modifier)
            .clickable { onClick() }
            .padding(horizontal = 16.dp, vertical = 7.dp),
        contentAlignment = Alignment.Center
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            val ink = if (f) pillInk() else Th.text
            if (icon >= 0) {
                Canvas(Modifier.size(13.dp).pencil()) { rpGlyph(icon, ink) }
                Spacer(Modifier.width(7.dp))
            }
            Text(trNav(label), color = ink, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
        }
    }
}

// Bouton de la carte « À suivre » : hauteur fixe, une seule ligne ; fill >= 0 : remplissage doré (compte à rebours).
@Composable
private fun UpBtn(label: String, fill: Float, req: FocusRequester?, modifier: Modifier = Modifier, onClick: () -> Unit) {
    var f by remember { mutableStateOf(false) }
    val sh = buttonSh(9.dp)
    Box(
        modifier.height(36.dp)
            .then(if (req != null) Modifier.focusRequester(req) else Modifier)
            .onFocusChanged { f = it.isFocused }
            .clip(sh)
            // Choisi : verre nettement plus clair + cadre doré (on voit tout de suite lequel OK va lancer).
            // Pas choisi : gris foncé, un cran plus clair que la carte, avec le fin liseré des tuiles (on voit sa forme).
            .background(if (f) (if (Th.solidFocus) Th.focusBg else Th.w(0x4D)) else Th.w(0x1F)).cloth(f, true)
            .then(if (f) Modifier.glassFrame(sh, width = 2.dp) else Modifier.glassEdge(sh))
            .clickable { onClick() },
        contentAlignment = Alignment.Center
    ) {
        // Compte à rebours : fine barre dorée qui se remplit en bas du bouton (comme la progression du bouton Reprendre).
        if (fill >= 0f) Box(
            Modifier.align(Alignment.BottomStart).padding(start = 14.dp, end = 14.dp, bottom = 5.dp).fillMaxWidth().height(3.dp)
                .clip(RoundedCornerShape(2.dp)).background(Th.w.copy(alpha = 0.18f))
        ) { Box(Modifier.fillMaxHeight().fillMaxWidth(fill).background(Th.bar)) }
        Text(tr(label), color = if (f && Th.solidFocus) Th.focusText else if (f) Th.w else Th.text.copy(alpha = 0.6f), fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(horizontal = 10.dp))
    }
}

// Boutons ronds avec de vraies icônes dessinées, toutes centrées
// kind : 0 = saut arrière, 1 = saut avant, 2 = lecture, 3 = pause, 4 = suivant, 5 = fermer, 6 = vitesse
@Composable
private fun RpBtn(kind: Int, label: String, req: FocusRequester? = null, big: Boolean = false, onClick: () -> Unit) {
    var f by remember { mutableStateOf(false) }
    val sz = if (big) 44.dp else 34.dp
    val sc by animateFloatAsState(if (f) 1.12f else 1f, label = "rpb")
    // Focus : même sélection que le reste de l'app (pastille du thème + cadre verre ; blanc plein en Contraste élevé).
    val ink = if (f) pillInk() else Th.w
    Box(
        Modifier.padding(horizontal = 5.dp).size(sz).scale(sc)
            .then(if (req != null) Modifier.focusRequester(req) else Modifier)
            .onFocusChanged { f = it.isFocused }
            .clip(roundOf(kind))
            .then(if (f) Modifier.background(pillFill()).cloth(true).glassFrame(roundOf(kind), width = 2.dp) else Modifier.glass(roundOf(kind)))
            .clickable { onClick() },
        contentAlignment = Alignment.Center
    ) {
        when (kind) {
            0, 1 -> {
                Canvas(Modifier.size(sz * 0.8f).pencil()) { rpSeek(kind == 1, ink) }
                Text(label, color = ink, fontSize = 8.sp, fontWeight = FontWeight.Bold)
            }
            6 -> Text(label, color = ink, fontSize = 11.sp, fontWeight = FontWeight.Bold)
            8 -> Box(Modifier.size(24.dp, 17.dp).border(1.5.dp, ink, RoundedCornerShape(3.dp)), contentAlignment = Alignment.Center) {
                Text(label, color = ink, fontSize = 9.sp, lineHeight = 9.sp, fontWeight = FontWeight.Bold, maxLines = 1, softWrap = false)
            }
            else -> Canvas(Modifier.size(sz * (if (kind == 7 || kind == 9 || kind == 10) 0.5f else 0.42f)).pencil()) { rpGlyph(kind, ink) }
        }
    }
}

private fun DrawScope.rpSeek(fwd: Boolean, col: Color) {
    val s = size.minDimension
    val c = Offset(s / 2f, s / 2f)
    val r = s * 0.40f
    val start = if (fwd) -60f else -120f
    val sweep = if (fwd) 300f else -300f
    drawArc(col, start, sweep, false, topLeft = Offset(c.x - r, c.y - r), size = Size(2f * r, 2f * r), style = Stroke(s * 0.08f))
    val th = Math.toRadians((start + sweep).toDouble())
    val p = Offset(c.x + r * cos(th).toFloat(), c.y + r * sin(th).toFloat())
    val d = if (fwd) Offset((-sin(th)).toFloat(), cos(th).toFloat()) else Offset(sin(th).toFloat(), (-cos(th)).toFloat())
    val n = Offset(-d.y, d.x)
    val h = s * 0.17f
    val tip = Offset(p.x + d.x * h * 1.1f, p.y + d.y * h * 1.1f)
    val b1 = Offset(p.x + n.x * h, p.y + n.y * h)
    val b2 = Offset(p.x - n.x * h, p.y - n.y * h)
    val path = Path().apply { moveTo(tip.x, tip.y); lineTo(b1.x, b1.y); lineTo(b2.x, b2.y); close() }
    drawPath(path, col)
}

private fun DrawScope.rpGlyph(kind: Int, col: Color) {
    val s = size.minDimension
    fun tri(x1: Float, y1: Float, x2: Float, y2: Float, x3: Float, y3: Float) {
        val pa = Path().apply { moveTo(x1 * s, y1 * s); lineTo(x2 * s, y2 * s); lineTo(x3 * s, y3 * s); close() }
        drawPath(pa, col)
    }
    when (kind) {
        2 -> tri(0.22f, 0.04f, 0.22f, 0.96f, 0.96f, 0.5f)
        3 -> {
            drawRect(col, Offset(0.12f * s, 0.06f * s), Size(0.28f * s, 0.88f * s))
            drawRect(col, Offset(0.60f * s, 0.06f * s), Size(0.28f * s, 0.88f * s))
        }
        4 -> {
            tri(0.04f, 0.06f, 0.04f, 0.94f, 0.72f, 0.5f)
            drawRect(col, Offset(0.78f * s, 0.06f * s), Size(0.17f * s, 0.88f * s))
        }
        9 -> {
            // Ciseaux : deux anneaux et deux lames croisées
            drawCircle(col, 0.14f * s, Offset(0.18f * s, 0.2f * s), style = Stroke(s * 0.08f))
            drawCircle(col, 0.14f * s, Offset(0.18f * s, 0.8f * s), style = Stroke(s * 0.08f))
            drawLine(col, Offset(0.3f * s, 0.28f * s), Offset(0.96f * s, 0.74f * s), s * 0.08f, StrokeCap.Round)
            drawLine(col, Offset(0.3f * s, 0.72f * s), Offset(0.96f * s, 0.26f * s), s * 0.08f, StrokeCap.Round)
        }
        7 -> {
            // Haut-parleur : boîtier + cône + deux ondes
            drawRect(col, Offset(0.04f * s, 0.36f * s), Size(0.22f * s, 0.28f * s))
            val cone = Path().apply { moveTo(0.26f * s, 0.36f * s); lineTo(0.56f * s, 0.12f * s); lineTo(0.56f * s, 0.88f * s); lineTo(0.26f * s, 0.64f * s); close() }
            drawPath(cone, col)
            drawArc(col, -40f, 80f, false, topLeft = Offset(0.40f * s, 0.30f * s), size = Size(0.40f * s, 0.40f * s), style = Stroke(s * 0.07f))
            drawArc(col, -50f, 100f, false, topLeft = Offset(0.38f * s, 0.14f * s), size = Size(0.62f * s, 0.72f * s), style = Stroke(s * 0.07f))
        }
        10 -> {
            // Options de lecture (audio, sous-titres, image) : trois réglettes avec curseurs
            for ((y, x) in listOf(0.2f to 0.68f, 0.5f to 0.32f, 0.8f to 0.58f)) {
                drawLine(col, Offset(0.06f * s, y * s), Offset(0.94f * s, y * s), s * 0.08f, StrokeCap.Round)
                drawCircle(col, 0.12f * s, Offset(x * s, y * s))
            }
        }
        5 -> {
            drawLine(col, Offset(0.1f * s, 0.1f * s), Offset(0.9f * s, 0.9f * s), s * 0.14f, StrokeCap.Round)
            drawLine(col, Offset(0.9f * s, 0.1f * s), Offset(0.1f * s, 0.9f * s), s * 0.14f, StrokeCap.Round)
        }
    }
}

// Vidéo HDR (HDR10 / HDR10+ / Dolby Vision en PQ, ou HLG).
private fun isHdr(p: ExoPlayer): Boolean = try {
    val t = p.videoFormat?.colorInfo?.colorTransfer
    t == C.COLOR_TRANSFER_ST2084 || t == C.COLOR_TRANSFER_HLG
} catch (e: Exception) { false }
