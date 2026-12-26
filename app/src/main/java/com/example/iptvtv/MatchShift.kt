@file:OptIn(androidx.media3.common.util.UnstableApi::class)

package com.example.iptvtv

import android.content.Context
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.MediaSource
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

// Pause et retour en arrière dans le lecteur d'un match (Football) : mêmes règles que le lecteur normal.
// Chaîne avec replay : tout de suite, avec le replay du fournisseur. Sans replay : timeshift lancé à la main (bouton « Timeshift »),
// sinon simple pause (plus de 5 s : retour au direct).
class MatchShift(private val ctx: Context, private val exo: ExoPlayer, private val scope: CoroutineScope, first: Channel) {
    // Chaîne regardée et son flux, tenus à jour à chaque affichage.
    var ch: Channel = first
    var url: String = first.url
    var cfg: Cfg? = null

    var t0 by mutableStateOf(0L)              // heure de début de ce qui est lu (0 = direct)
    var pend by mutableStateOf<Long?>(null)   // heure demandée, chargée après une courte pause
    var local by mutableStateOf(false)        // t0 vient du timeshift
    var paused by mutableStateOf(false)
    var pauseAt by mutableStateOf(0L)         // simple pause du direct
    var touch by mutableStateOf(0L)           // dernière action : la barre reste visible un moment
    var msg by mutableStateOf(false)          // ⏪ ⏩ sans timeshift

    val engaged: Boolean get() = t0 != 0L || pend != null || pauseAt != 0L
    val replay: Boolean get() = Catchup.liveOk(ch)
    // Chaîne en cours d'enregistrement : pause et retour dans l'enregistrement.
    private val recOn: Boolean get() = OneLine.own(url)?.ready == true
    val can: Boolean get() = replay || recOn || (Tshift.on && Tshift.chId == ch.id)

    fun cur(): Long {
        val now = System.currentTimeMillis()
        pend?.let { return it }
        if (t0 != 0L) return (t0 + exo.currentPosition.coerceAtLeast(0L)).coerceAtMost(now)
        return if (pauseAt != 0L) pauseAt else now
    }

    fun reset() { t0 = 0L; pend = null; paused = false; pauseAt = 0L; local = false; touch = 0L }

    private fun loadLive() {
        try {
            exo.setMediaItem(MediaItem.fromUri(StreamHdr.split(url).first))
            exo.prepare()
            exo.playWhenReady = true
        } catch (e: Exception) { }
    }

    fun load(x: Pair<MediaSource, Long>) {
        try {
            exo.setMediaSource(x.first)
            exo.prepare()
            exo.playWhenReady = true
        } catch (e: Exception) { }
        t0 = x.second; local = true; pend = null; paused = false; pauseAt = 0L
    }

    // Lance le timeshift (une seule connexion : le direct est arrêté d'abord).
    fun start() {
        val g = cfg ?: return
        if (Tshift.active) return
        val id = ch.id
        reset()
        try { exo.stop() } catch (e: Exception) { }
        Toast.makeText(ctx, tr("Starting timeshift…"), Toast.LENGTH_SHORT).show()
        scope.launch {
            val err = Tshift.start(ctx, g, id, url)
            if (ch.id != id || err == "") return@launch
            val x = if (err == null) Tshift.at(Tshift.startAt()) else null
            if (x != null) { load(x); touch = System.currentTimeMillis() }
            else {
                Toast.makeText(ctx, tr(err ?: "Timeshift could not start"), Toast.LENGTH_LONG).show()
                end()
            }
        }
    }

    // Arrête le timeshift : le lecteur principal recharge la chaîne en direct.
    fun end() {
        reset()
        try { exo.stop() } catch (e: Exception) { }
        Tshift.stop()
        Tshift.back++
    }

    fun goLive() {
        val now = System.currentTimeMillis()
        if (local && Tshift.on) {
            if (pend == null && cur() >= now - 20000L) { paused = false; exo.playWhenReady = true }
            else Tshift.at(now - 6000L)?.let { load(it) }
            return
        }
        val was = t0 != 0L
        val t = touch
        reset()
        touch = t
        if (was) loadLive() else exo.playWhenReady = true
    }

    private fun jump(t: Long) {
        val now = System.currentTimeMillis()
        if (t >= now - 5000L) { goLive(); return }
        pauseAt = 0L
        // Déjà dans le replay chargé : simple déplacement.
        if (t0 != 0L && pend == null && exo.isCurrentMediaItemSeekable) {
            val off = t - t0
            val dur = exo.duration
            if (off >= 0L && (dur <= 0L || off < dur - 2000L)) {
                try { exo.seekTo(off) } catch (e: Exception) { }
                if (paused) { paused = false; exo.playWhenReady = true }
                return
            }
        }
        pend = if (local) t.coerceAtLeast(Tshift.first()) else if (recOn) t.coerceAtLeast(OneLine.own(url)?.firstTime() ?: t) else t.coerceAtLeast(now - ch.arch * 86400000L + 60000L)
    }

    // ⏪ ⏩ : saut réglé dans Settings ; maintenu : 5 fois plus.
    fun key(d: Int, rep: Int) {
        if (!can) { if (rep == 0) msg = true; return }
        touch = System.currentTimeMillis()
        jump(cur() + d * (if (rep >= 3) 5 else 1) * KeyMap.tsJump(ctx) * 1000L)
    }

    // ⏯
    fun toggle() {
        touch = System.currentTimeMillis()
        if (t0 != 0L || pend != null) { paused = !paused; exo.playWhenReady = !paused; return }
        if (pauseAt == 0L) { pauseAt = touch; paused = true; exo.playWhenReady = false; return }
        val at = pauseAt
        pauseAt = 0L; paused = false
        val g = cfg
        if (recOn && g != null) {
            // Chaîne en cours d'enregistrement : on repart de l'image exacte de la pause (la suite est sur le disque).
            val from = OneLine.own(url)?.seenFrom ?: 0L
            val id = ch.id
            exo.playWhenReady = true
            if (from > 0L) scope.launch {
                if (Tshift.start(ctx, g, id, url) == null && ch.id == id && t0 == 0L && pend == null) { t0 = from; local = true }
            }
            return
        }
        val long = touch - at > 5000L
        if (long && (replay || recOn)) jump(at)
        else if (long) loadLive()
        else exo.playWhenReady = true
    }

    // Charge l'heure demandée.
    suspend fun fire(t: Long) {
        if (local) {
            delay(400)
            val x = Tshift.at(t)
            if (x != null) load(x) else pend = null
            return
        }
        if (recOn) {
            val x = if (Tshift.start(ctx, cfg ?: return, ch.id, url) == null) Tshift.at(t) else null
            if (x != null) load(x) else pend = null
            return
        }
        delay(700)
        val s = (t / 60000L) * 60000L
        val u = Catchup.at(ch, s, (System.currentTimeMillis() - s) / 60000L + 120L)
        if (u == null) { pend = null; return }
        try {
            // Le serveur démarre à la minute : on se place ensuite à la seconde voulue.
            exo.setMediaItem(MediaItem.fromUri(u), (t - s).coerceAtLeast(0L))
            exo.prepare()
            exo.playWhenReady = true
        } catch (e: Exception) { }
        t0 = s; paused = false; pend = null
    }

    fun leave() {
        if (Tshift.active) end()
        else if (t0 != 0L || pend != null || pauseAt != 0L) { reset(); loadLive() }
    }

    val listener = object : Player.Listener {
        override fun onPlaybackStateChanged(state: Int) {
            if (state != Player.STATE_ENDED || t0 == 0L) return
            if (!local) { goLive(); return }
            if (!Tshift.on) return
            val x = Tshift.after()
            if (x != null) load(x)
            else { Toast.makeText(ctx, tr("Timeshift stopped"), Toast.LENGTH_LONG).show(); end() }
        }
        override fun onPlayerError(error: androidx.media3.common.PlaybackException) {
            if (local && Tshift.on) pend = cur() + 2000L
        }
    }
}

@Composable
fun rememberMatchShift(exo: ExoPlayer, ch: Channel, url: String, cfg: Cfg): MatchShift {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val s = remember(exo) { MatchShift(ctx, exo, scope, ch) }
    s.ch = ch; s.url = url; s.cfg = cfg
    // Autre chaîne, autre match ou autre version : la nouvelle démarre en direct (lancée par le lecteur principal).
    val born = remember { booleanArrayOf(true) }
    LaunchedEffect(ch.id, url) { if (born[0]) born[0] = false else s.reset() }
    LaunchedEffect(s.pend) { s.pend?.let { s.fire(it) } }
    LaunchedEffect(s.msg) { if (s.msg) { delay(2500); s.msg = false } }
    // Arrêté ailleurs (bouton Home) : l'affichage revient au direct.
    LaunchedEffect(Tshift.on) { if (!Tshift.on && s.local) s.reset() }
    DisposableEffect(s) {
        exo.addListener(s.listener)
        onDispose { exo.removeListener(s.listener); s.leave() }
    }
    // Appli quittée (bouton Home) : au retour, la chaîne repart en direct.
    val owner = androidx.compose.ui.platform.LocalLifecycleOwner.current
    DisposableEffect(owner, s) {
        val o = androidx.lifecycle.LifecycleEventObserver { _, e -> if (e == androidx.lifecycle.Lifecycle.Event.ON_STOP) s.reset() }
        owner.lifecycle.addObserver(o)
        onDispose { owner.lifecycle.removeObserver(o) }
    }
    return s
}

private fun behindTxt(ms: Long): String {
    val m = (ms / 60000L).coerceAtLeast(0L)
    return if (m >= 60) "−${m / 60} h ${m % 60} min" else if (m == 0L) "−${(ms / 1000L).coerceAtLeast(0L)} s" else "−$m min"
}

// Ligne au-dessus de la barre du match, à la place des buteurs : point = où l'on est, partie claire = jusqu'où va le direct.
// from / to à 0 : simple pause, sans ligne.
@Composable
fun MatchLine(from: Long, to: Long, now: Long, pos: Long, paused: Boolean, note: String, modifier: Modifier = Modifier, focus: Boolean = false) {
    val behind = pos < now - 25000L
    // note : court message à la place de la ligne (timeshift arrêté, aucun autre match…).
    if (note.isNotEmpty() || to <= from) {
        Box(modifier.height(40.dp), contentAlignment = Alignment.Center) {
            if (note.isNotEmpty()) Text(tr(note), color = Th.w, fontSize = 12.sp, fontWeight = FontWeight.Medium, maxLines = 1)
            else Row(verticalAlignment = Alignment.CenterVertically) {
                TsGlyph(1, Th.w, Modifier.padding(end = 6.dp).size(10.dp))
                Text(tr("Paused"), color = Th.w, fontSize = 12.sp, fontWeight = FontWeight.Bold, maxLines = 1)
            }
        }
        return
    }
    val len = (to - from).toFloat()
    val fLive = ((now - from) / len).coerceIn(0f, 1f)
    val fPos = if (behind) ((pos - from) / len).coerceIn(0f, 1f) else fLive
    BoxWithConstraints(modifier.height(40.dp)) {
        val w = maxWidth
        val lw = 96.dp
        Column(Modifier.fillMaxWidth().padding(top = 2.dp)) {
            // Le retard, au-dessus du point.
            Box(Modifier.offset(x = (w * fPos - lw / 2).coerceIn(0.dp, w - lw)).width(lw).height(17.dp), contentAlignment = Alignment.Center) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (paused) TsGlyph(1, Th.w, Modifier.padding(end = 6.dp).size(10.dp))
                    Text(if (behind) behindTxt(now - pos) else tr("NOW") + " ›", color = Th.w, fontSize = 12.sp, lineHeight = 15.sp, fontWeight = FontWeight.Bold, maxLines = 1, softWrap = false)
                }
            }
            Box(Modifier.fillMaxWidth().height(18.dp)) {
                // Ligne choisie (Haut) : plus épaisse, avec un gros point.
                val lh = if (focus) 6.dp else 4.dp
                val dot = if (focus) 18.dp else 12.dp
                val sh = RoundedCornerShape(3.dp)
                Box(Modifier.align(Alignment.CenterStart).fillMaxWidth().height(lh).clip(sh).background(Th.w(0x55)))
                if (behind) Box(Modifier.align(Alignment.CenterStart).width(w * fLive).height(lh).clip(sh).background(Th.w(0x80)))
                Box(Modifier.align(Alignment.CenterStart).width(w * fPos).height(lh).clip(sh).background(Th.sel))
                Box(
                    Modifier.align(Alignment.CenterStart).offset(x = (w * fPos - dot / 2).coerceIn(0.dp, w - dot)).size(dot).clip(CircleShape)
                        .background(Th.sel).border(if (focus) 3.dp else 2.dp, Th.w.copy(alpha = if (focus) 1f else 0.85f), CircleShape)
                )
            }
        }
    }
}

// Barre du match cachée : petite pastille en haut à droite, comme dans le lecteur normal.
@Composable
fun MatchShiftPill(late: Long, paused: Boolean, modifier: Modifier = Modifier) {
    Row(
        modifier.padding(top = 28.dp, end = 40.dp).clip(RoundedCornerShape(18.dp))
            .background(Th.guideBg.copy(alpha = 0.88f)).border(1.dp, Th.text.copy(alpha = 0.14f), RoundedCornerShape(18.dp))
            .padding(horizontal = 14.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (paused) TsGlyph(1, Th.sel, Modifier.padding(end = 8.dp).size(12.dp))
        else ReplayIcon(Th.sel, 14.dp, Modifier.padding(end = 8.dp))
        Text((if (paused) tr("Paused") + " · " else "") + behindTxt(late), color = Th.text, fontSize = 15.sp, fontWeight = FontWeight.Bold)
    }
}
