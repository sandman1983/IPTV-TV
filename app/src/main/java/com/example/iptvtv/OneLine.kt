@file:OptIn(androidx.media3.common.util.UnstableApi::class)

package com.example.iptvtv

import android.content.Context
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.system.Os
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.datasource.BaseDataSource
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.exoplayer.source.MediaSource
import androidx.media3.exoplayer.source.ProgressiveMediaSource
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import java.io.IOException
import java.io.InterruptedIOException

// Abonnement à une seule connexion : pendant un enregistrement, c'est lui qui la tient.
// - La chaîne enregistrée se regarde dans le fichier en cours d'écriture (quelques secondes de retard, pause et retour possibles).
// - Les autres chaînes, films et replays du même compte sont refusés tant que l'enregistrement tourne (l'app demande d'abord).
// Tous les lecteurs passent par « gate » : aucun ne peut prendre la connexion par accident.
// Les flux sans compte (listes publiques) et les comptes à plusieurs connexions ne sont pas concernés.
object OneLine {
    const val BUSY = "A recording is using your connection"

    // Enregistrements en cours sur un compte limité : compte -> enregistrement.
    val live = mutableStateMapOf<String, RecSess>()
    // Deux enregistrements en même temps sur le même compte : (nouveau, ancien), à trancher.
    var clash by mutableStateOf<Pair<String, String>?>(null)
    // Enregistrements qui ont attendu la connexion (pour expliquer pourquoi ils ont manqué).
    val waited: MutableSet<String> = java.util.concurrent.ConcurrentHashMap.newKeySet()
    // Dernière fermeture d'un enregistrement : le fournisseur met un instant à voir la connexion libre.
    @Volatile var freedAt = 0L

    private val XT = Regex("^(https?://[^/]+)(?:/.*)?/(?:live|movie|series|timeshift)/([^/]+)/([^/]+)/(?:[^/]+/)*\\d+(?:\\.\\w+)?$")
    private val SHORT = Regex("^(https?://[^/]+)/([^/]{4,})/([^/]{4,})/\\d+(?:\\.ts|\\.m3u8)?$")

    private fun account(url: String): String {
        val u = StreamHdr.split(url).first
        val m = XT.find(u) ?: SHORT.find(u) ?: return ""
        return m.groupValues[1].substringAfter("://").lowercase() + "|" + m.groupValues[2]
    }

    // Nombre de connexions annoncé par le compte (1 tant qu'on ne sait pas).
    private val max = java.util.concurrent.ConcurrentHashMap<String, Int>()
    private var loaded = false
    fun load(c: Context) {
        if (loaded) return
        loaded = true
        for ((k, v) in c.getSharedPreferences("oneline", 0).all) if (v is Int) max[k] = v
    }
    fun setMax(c: Context?, host: String, user: String, n: Int) {
        if (n <= 0) return
        val k = host.trim().trimEnd('/').substringAfter("://").substringBefore('/').lowercase() + "|" + user
        max[k] = n
        c?.getSharedPreferences("oneline", 0)?.edit()?.putInt(k, n)?.apply()
    }

    // Compte limité à une connexion dont dépend cette adresse ; "" = pas de limite.
    fun key(url: String): String {
        val a = account(url)
        return if (a.isEmpty() || (max[a] ?: 1) > 1) "" else a
    }

    // Même chaîne (le format .ts ou .m3u8 ne compte pas).
    private fun same(a: String, b: String): Boolean {
        fun n(u: String) = StreamHdr.split(u).first.removeSuffix(".ts").removeSuffix(".m3u8")
        return n(a) == n(b)
    }

    fun holder(url: String): RecSess? = if (live.isEmpty()) null else key(url).let { if (it.isEmpty()) null else live[it] }
    // Cette chaîne est en cours d'enregistrement (sur un compte limité).
    fun own(url: String): RecSess? = holder(url)?.takeIf { same(it.url, url) }
    // Un autre flux que celui-ci tient la connexion.
    fun blocks(url: String): RecSess? = holder(url)?.takeIf { !same(it.url, url) }

    // Ce que le lecteur principal doit savoir : change quand il doit relancer la chaîne.
    fun stateOf(url: String?): String {
        if (url == null) return ""
        val s = holder(url) ?: return ""
        return (if (same(s.url, url)) "own" else "busy") + s.id + s.born
    }

    // ----- Lecteurs ouverts -----
    private val players = java.util.WeakHashMap<Player, () -> Unit>()
    // onKick : l'enregistrement prend la connexion que ce lecteur utilisait.
    fun join(p: Player, onKick: () -> Unit) { players[p] = onKick }
    fun leave(p: Player) { players.remove(p); faded.remove(p) }
    // Minuterie de sommeil : le son des lecteurs baisse (1 = normal, 0 = muet), puis retrouve son niveau. (fil principal)
    private val faded = java.util.WeakHashMap<Player, Float>()
    fun fade(k: Float) {
        try {
            if (k >= 1f) { for ((p, v) in faded.entries.map { it.key to it.value }) p.volume = v; faded.clear() }
            else for (p in players.keys.toList()) { val v = faded.getOrPut(p) { p.volume }; p.volume = v * k }
        } catch (e: Exception) { }
    }
    private fun urlOf(p: Player): String = try { p.currentMediaItem?.localConfiguration?.uri?.toString().orEmpty() } catch (e: Exception) { "" }

    // Un lecteur utilise-t-il ce compte pour autre chose que cette chaîne ? (fil principal)
    fun inUse(url: String): Boolean {
        val k = key(url)
        if (k.isEmpty()) return false
        return players.keys.toList().any { p -> p.playbackState != Player.STATE_IDLE && urlOf(p).let { key(it) == k && !same(it, url) } }
    }

    private val ui = android.os.Handler(android.os.Looper.getMainLooper())

    // L'enregistrement prend la connexion : tout ce qui l'utilisait s'arrête, et on laisse au fournisseur le temps de le voir.
    suspend fun claim(s: RecSess) {
        live[s.key] = s
        val done = CompletableDeferred<Unit>()
        ui.post {
            try {
                if (Tshift.active && Tshift.key == s.key) { Tshift.stop(); Tshift.back++ }
                for ((p, kick) in players.entries.map { it.key to it.value }) {
                    if (p.playbackState != Player.STATE_IDLE && key(urlOf(p)) == s.key) { p.stop(); kick() }
                }
            } catch (e: Exception) { }
            done.complete(Unit)
        }
        kotlinx.coroutines.withTimeoutOrNull(2000L) { done.await() }
        delay(1200)
    }

    fun release(s: RecSess) {
        s.finish()
        freedAt = System.currentTimeMillis()
        ui.post { if (Tshift.watches(s)) { Tshift.stop(); Tshift.back++ } }
        if (live[s.key] === s) live.remove(s.key)
    }

    // Laisse au fournisseur le temps de fermer la connexion de l'enregistrement qui vient de finir.
    suspend fun settle() {
        val w = 1300L - (System.currentTimeMillis() - freedAt)
        if (w > 0L) delay(w)
    }

    // ----- Le passage obligé des lecteurs -----
    fun gate(f: MediaSource.Factory): MediaSource.Factory = Gate(f)

    private class Gate(private val f: MediaSource.Factory) : MediaSource.Factory by f {
        override fun createMediaSource(mediaItem: MediaItem): MediaSource {
            val u = mediaItem.localConfiguration?.uri?.toString().orEmpty()
            val s = holder(u) ?: return f.createMediaSource(mediaItem)
            if (same(s.url, u)) {
                val at = s.nearLive()
                if (at != null) s.seenFrom = at[1]
                if (at != null) return tsSource(mediaItem) { TsReader(RecView(s), at[0]) }
            }
            return tsSource(mediaItem) { NoLine() }
        }
    }

    fun tsSource(item: MediaItem, open: () -> DataSource): MediaSource {
        // Mêmes réglages de lecture que le direct.
        val extractors = androidx.media3.extractor.DefaultExtractorsFactory()
            .setTsExtractorFlags(
                androidx.media3.extractor.ts.DefaultTsPayloadReaderFactory.FLAG_ALLOW_NON_IDR_KEYFRAMES or
                    androidx.media3.extractor.ts.DefaultTsPayloadReaderFactory.FLAG_DETECT_ACCESS_UNITS
            )
        return ProgressiveMediaSource.Factory(DataSource.Factory { open() }, extractors).createMediaSource(item)
    }

    private class NoLine : BaseDataSource(false) {
        override fun open(dataSpec: DataSpec): Long = throw IOException(BUSY)
        override fun read(buffer: ByteArray, offset: Int, length: Int): Int = C.RESULT_END_OF_INPUT
        override fun getUri(): Uri? = null
        override fun close() { }
    }
}

// Un enregistrement en cours, lisible pendant qu'il s'écrit.
class RecSess(val id: String, val chId: Int, val url: String, val key: String) {
    val born = System.currentTimeMillis()
    // Assez de données pour regarder la chaîne.
    var ready by mutableStateOf(false)
        private set
    @Volatile var bad = false          // format ou disque qui ne permet pas la lecture pendant l'écriture
        private set
    @Volatile var done = false
        private set
    // Heure du début de ce que le lecteur principal est en train de lire (heure affichée = seenFrom + position).
    @Volatile var seenFrom = 0L
    // Où la dernière lecture s'est arrêtée (fin d'une connexion).
    @Volatile var readEnd = 0L
    private val lock = Any()
    private var fd: ParcelFileDescriptor? = null
    private var users = 0
    private var head = 0L
    private var fresh = true
    private val breaks = ArrayList<Long>()       // début de chaque connexion
    private val idx = ArrayList<LongArray>()     // [octet, heure] toutes les 0,5 s

    // Le même fichier, ouvert en lecture (null = ce disque ne le permet pas).
    fun attach(p: ParcelFileDescriptor?) { synchronized(lock) { fd = p; if (p == null) bad = true; Unit } }

    // Nouvelle connexion au flux : les heures internes de la vidéo y repartent de zéro.
    fun cut() { synchronized(lock) { fresh = true } }

    // Octets qui viennent d'être écrits dans le fichier.
    fun wrote(b: ByteArray, off: Int, len: Int) {
        if (len <= 0) return
        val now = System.currentTimeMillis()
        synchronized(lock) {
            if (head == 0L && !bad) {
                // Seul le format habituel de la télévision (MPEG-TS) peut être repris au milieu.
                if (len > 376 && (0 until 188).none { b[off + it] == SYNC && b[off + it + 188] == SYNC }) bad = true
                else try {
                    val t = ByteArray(1)
                    if (Os.pread(fd!!.fileDescriptor, t, 0, 1, 0L) != 1 || t[0] != b[off]) bad = true
                } catch (e: Exception) { bad = true }
            }
            if (fresh) { fresh = false; breaks.add(head); idx.add(longArrayOf(head, now)) }
            else if (now - idx.last()[1] >= 500L) idx.add(longArrayOf(head, now))
            head += len
        }
        if (!ready && !bad && head > 400_000L) ready = true
    }

    // Enregistrement terminé : ceux qui lisent encore vont au bout, puis le fichier est refermé.
    fun finish() { synchronized(lock) { done = true; shut() } }
    fun enter() { synchronized(lock) { users++ } }
    fun exit() { synchronized(lock) { users--; shut() } }
    private fun shut() { if (done && users <= 0) { try { fd?.close() } catch (e: Exception) { }; fd = null } }

    fun firstTime(): Long = synchronized(lock) { idx.firstOrNull()?.get(1) } ?: System.currentTimeMillis()

    // Point de départ pour l'heure t : [octet (début d'un paquet), heure].
    fun find(t: Long): LongArray? = synchronized(lock) {
        if (bad || idx.isEmpty()) return@synchronized null
        var lo = 0
        var hi = idx.size - 1
        while (lo < hi) { val m = (lo + hi + 1) / 2; if (idx[m][1] <= t) lo = m else hi = m - 1 }
        spot(idx[lo])
    }

    // Presque au direct (4 s de réserve). Juste après une coupure du flux : au début de la nouvelle connexion, sans revoir la fin de l'ancienne.
    fun nearLive(): LongArray? = synchronized(lock) {
        if (bad || idx.isEmpty()) return@synchronized null
        val now = System.currentTimeMillis()
        val e = breaks.lastOrNull()?.let { b -> idx.lastOrNull { it[0] == b } }
        if (e != null && e[1] > now - 4000L && (breaks.size > 1)) spot(e) else find(now - 4000L)
    }

    private fun spot(e: LongArray): LongArray {
        val base = breaks.lastOrNull { it <= e[0] } ?: 0L
        return longArrayOf(base + (e[0] - base) / 188L * 188L, e[1])
    }

    // La connexion suivante commence-t-elle exactement ici ?
    fun nextAt(pos: Long): LongArray? = synchronized(lock) { if (pos in breaks) idx.firstOrNull { it[0] == pos }?.let { spot(it) } else null }

    // -1 = fin de la connexion commencée à « from » ; 0 = rien de nouveau pour l'instant.
    fun read(from: Long, pos: Long, b: ByteArray, off: Int, len: Int): Int = synchronized(lock) {
        val end = breaks.firstOrNull { it > from } ?: Long.MAX_VALUE
        val lim = minOf(end, head)
        if (pos >= lim) return@synchronized if (pos >= end || done) -1 else 0
        val f = fd ?: return@synchronized -1
        try { Os.pread(f.fileDescriptor, b, off, minOf(len.toLong(), lim - pos).toInt(), pos) }
        catch (e: android.system.ErrnoException) { throw IOException("The storage does not answer", e) }
    }

    private companion object { const val SYNC: Byte = 0x47 }
}

// La lecture d'un enregistrement en cours, avec les mêmes commandes que le timeshift.
class RecView(val s: RecSess) : TsData {
    override val closed = CompletableDeferred<Unit>()
    override val head: Long get() = if (s.ready) 1_000_000L else 0L
    override val err: String get() = if (s.bad) "This channel cannot be watched while it is recording" else ""
    @Volatile override var stopped = false
        private set
    override val folder = ""

    override fun begin(scope: CoroutineScope) { }
    // L'enregistrement continue : seule la lecture s'arrête.
    override fun end(scope: CoroutineScope) { stopped = true; closed.complete(Unit) }
    override fun firstTime(): Long = s.firstTime()
    override fun find(t: Long): LongArray? = s.find(t)
    override fun next(): LongArray? = if (stopped) null else s.nextAt(s.readEnd)
    override fun enter() = s.enter()
    override fun exit() = s.exit()

    override fun read(from: Long, pos: Long, b: ByteArray, off: Int, len: Int): Int {
        while (true) {
            val n = if (stopped) -1 else s.read(from, pos, b, off, len)
            if (n > 0) return n
            if (n < 0) { if (!stopped) s.readEnd = pos; return -1 }
            try { Thread.sleep(20) } catch (e: InterruptedException) { Thread.currentThread().interrupt(); throw InterruptedIOException() }
        }
    }
}
