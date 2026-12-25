@file:OptIn(androidx.media3.common.util.UnstableApi::class)

package com.example.iptvtv

import android.content.Context
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.provider.DocumentsContract
import android.system.Os
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.datasource.BaseDataSource
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.exoplayer.source.MediaSource
import androidx.media3.exoplayer.source.ProgressiveMediaSource
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File
import java.io.IOException
import java.io.InterruptedIOException
import java.io.OutputStream
import java.net.HttpURLConnection
import java.net.URL

// Timeshift lancé à la main (comme sur Vu+), pour les chaînes sans replay.
// Une seule connexion au fournisseur : elle remplit des fichiers (clé USB du dossier DVR, sinon stockage de l'app),
// et le lecteur lit ces fichiers. Tant qu'il n'est pas lancé, rien ici ne sert et le direct est inchangé.
// Ce que le lecteur lit en timeshift : nos fichiers (TsSess), ou un enregistrement en cours (RecView, OneLine.kt).
interface TsData {
    val closed: CompletableDeferred<Unit>
    val head: Long
    val err: String
    val stopped: Boolean
    val folder: String
    fun begin(scope: CoroutineScope)
    fun end(scope: CoroutineScope)
    fun firstTime(): Long
    fun find(t: Long): LongArray?
    fun next(): LongArray?
    fun read(from: Long, pos: Long, b: ByteArray, off: Int, len: Int): Int
    fun enter() { }
    fun exit() { }
}

object Tshift {
    // Lancé et prêt (le lecteur lit les fichiers).
    var on by mutableStateOf(false)
        private set
    var chId = 0
        private set
    // Augmenté pour demander au lecteur principal de revenir au direct normal.
    var back by mutableStateOf(0)

    @Volatile private var sess: TsData? = null
    private var closing: TsData? = null
    // Compte utilisé (abonnement à une connexion), et enregistrement lu le cas échéant.
    @Volatile var key = ""
        private set
    fun watches(r: RecSess): Boolean = (sess as? RecView)?.s === r
    private val io = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    // En cours de démarrage ou lancé.
    val active: Boolean get() = sess != null

    // Lance l'enregistrement. Le lecteur doit déjà être arrêté (une seule connexion). null = prêt, sinon le message d'erreur.
    suspend fun start(ctx: Context, cfg: Cfg, id: Int, url: String): String? {
        stopWait()
        // Chaîne en cours d'enregistrement : on lit l'enregistrement, sans rien ouvrir chez le fournisseur.
        val r = OneLine.own(url)
        if (r != null && r.ready) {
            sess = RecView(r); chId = id; key = ""; on = true
            return null
        }
        if (OneLine.holder(url) != null) return OneLine.BUSY
        key = OneLine.key(url)
        val su = StreamHdr.split(url)
        val s = TsSess(ctx.applicationContext, cfg.dvrUri, su.first, su.second)
        sess = s
        chId = id
        // Le temps que le fournisseur voie l'ancienne connexion fermée (sinon erreur 458).
        delay(700)
        if (sess !== s) return ""
        s.begin(io)
        withTimeoutOrNull(25_000L) { while (s.head < 200_000L && s.err.isEmpty() && !s.stopped) delay(100) }
        if (sess !== s) return ""
        if (s.err.isEmpty() && s.head >= 200_000L) { on = true; return null }
        val e = s.err.ifEmpty { "The channel did not answer" }
        stop()
        return e
    }

    fun stop() {
        val s = sess ?: return
        sess = null
        on = false
        closing = s
        s.end(io)
    }

    // Arrête et attend que la connexion soit vraiment fermée. Ne fait rien (et n'attend pas) si le timeshift n'est pas lancé.
    suspend fun stopWait() {
        stop()
        val s = closing ?: return
        withTimeoutOrNull(3000L) { s.closed.await() }
        delay(300)
        if (closing === s) closing = null
    }

    // Où commencer : le début de nos fichiers ; dans un enregistrement déjà en cours, presque au direct.
    fun startAt(): Long = if (sess is RecView) System.currentTimeMillis() - 6000L else 0L

    // Plus ancien moment gardé.
    fun first(): Long = sess?.firstTime() ?: System.currentTimeMillis()

    // Source à lire à partir de l'heure t, avec l'heure exacte de son début.
    fun at(t: Long): Pair<MediaSource, Long>? = sess?.let { s -> s.find(t)?.let { source(s, it[0]) to it[1] } }

    // Le lecteur a fini un morceau (coupure du flux, ou trop vieux et effacé) : la suite, ou null s'il n'y en a plus.
    fun after(): Pair<MediaSource, Long>? = sess?.let { s -> s.next()?.let { source(s, it[0]) to it[1] } }

    private fun source(s: TsData, off: Long): MediaSource {
        // Mêmes réglages de lecture que le direct.
        val extractors = androidx.media3.extractor.DefaultExtractorsFactory()
            .setTsExtractorFlags(
                androidx.media3.extractor.ts.DefaultTsPayloadReaderFactory.FLAG_ALLOW_NON_IDR_KEYFRAMES or
                    androidx.media3.extractor.ts.DefaultTsPayloadReaderFactory.FLAG_DETECT_ACCESS_UNITS
            )
        return ProgressiveMediaSource.Factory(DataSource.Factory { TsReader(s, off) }, extractors)
            .createMediaSource(MediaItem.fromUri("tshift://live/$off"))
    }

    // Au démarrage de l'app : efface ce qu'un timeshift interrompu (app tuée, coupure de courant) a laissé.
    fun cleanup(ctx: Context) {
        val app = ctx.applicationContext
        io.launch { for (u in left(app)) if (sess?.folder != u) wipe(app, u) }
    }

    private fun left(app: Context): Set<String> =
        (app.getSharedPreferences("tshift", 0).getStringSet("dirs", emptySet()) ?: emptySet()).toSet()

    @Synchronized
    fun note(app: Context, u: String, add: Boolean) {
        val l = left(app)
        app.getSharedPreferences("tshift", 0).edit().putStringSet("dirs", if (add) l + u else l - u).apply()
    }

    fun wipe(app: Context, u: String) {
        try {
            val x = Uri.parse(u)
            if (x.scheme == "file") File(x.path ?: return).deleteRecursively()
            else DocumentsContract.deleteDocument(app.contentResolver, x)
            note(app, u, false)
        } catch (e: java.io.FileNotFoundException) { note(app, u, false)
        } catch (e: Exception) { }   // clé absente : on réessaiera au prochain démarrage
    }
}

// Erreur sans espoir (plus de place, format inconnu) : pas de nouvel essai.
private class TsHard(m: String) : IOException(m)

private class TsChunk(val pfd: ParcelFileDescriptor, val del: () -> Unit) {
    private var shut = false
    @Synchronized fun read(b: ByteArray, o: Int, n: Int, at: Long): Int = if (shut) -1 else Os.pread(pfd.fileDescriptor, b, o, n, at)
    @Synchronized fun write(b: ByteArray, o: Int, n: Int, at: Long): Int {
        if (shut) throw TsHard("Timeshift stopped")
        return Os.pwrite(pfd.fileDescriptor, b, o, n, at)
    }
    @Synchronized fun close() { if (!shut) { shut = true; try { pfd.close() } catch (e: Exception) { } } }
}

class TsSess(private val app: Context, private val dvrUri: String, private val url: String, hdr: Map<String, String>) : TsData {
    private val hdrs = mapOf("User-Agent" to "VLC/3.0.18 LibVLC/3.0.18") + hdr
    override val closed = CompletableDeferred<Unit>()
    @Volatile override var head = 0L           // octets écrits depuis le début
        private set
    @Volatile override var err = ""
        private set
    @Volatile override var stopped = false
        private set
    @Volatile override var folder = ""
        private set
    @Volatile private var failed = false
    @Volatile private var readEnd = 0L // où le lecteur s'est arrêté
    @Volatile private var conn: HttpURLConnection? = null
    private var job: Job? = null
    private var hls = false
    private var fresh = true
    private var maxBytes = 0L

    // Tout ce qui suit est protégé par « lock ».
    private val lock = Any()
    private var first = 0L            // plus ancien octet encore gardé
    private val chunks = HashMap<Long, TsChunk>()
    private val breaks = ArrayList<Long>()       // début de chaque connexion (les heures du flux y repartent de zéro)
    private val idx = ArrayList<LongArray>()     // [octet, heure] toutes les 0,5 s

    override fun begin(scope: CoroutineScope) {
        if (stopped) return
        job = scope.launch {
            try {
                prepare()
                pump()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (!stopped) { err = e.message ?: "Error"; failed = true }
            } finally {
                closed.complete(Unit)
            }
        }
    }

    override fun end(scope: CoroutineScope) {
        stopped = true
        val j = job
        if (j == null) closed.complete(Unit)
        scope.launch {
            try { conn?.disconnect() } catch (e: Exception) { }
            j?.cancel()
            j?.join()
            val l = synchronized(lock) { chunks.values.toList().also { chunks.clear() } }
            for (c in l) c.close()
            if (folder.isNotEmpty()) Tshift.wipe(app, folder)
        }
    }

    // ---- Écriture ----

    // Dossier : sur la clé USB (dossier DVR) si elle marche, sinon dans le stockage de l'app.
    private fun prepare() {
        var why: Exception? = null
        for (usb in if (dvrUri.isNotBlank()) listOf(true, false) else listOf(false)) {
            try {
                folder = if (usb) {
                    val tree = Uri.parse(dvrUri)
                    val parent = DocumentsContract.buildDocumentUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree))
                    (DocumentsContract.createDocument(app.contentResolver, parent, DocumentsContract.Document.MIME_TYPE_DIR, "timeshift")
                        ?: throw IOException("Cannot write in the DVR folder")).toString()
                } else {
                    val d = File(app.getExternalFilesDir(null) ?: app.filesDir, "timeshift/" + System.currentTimeMillis())
                    if (!d.mkdirs()) throw IOException("Cannot write in the storage")
                    Uri.fromFile(d).toString()
                }
                Tshift.note(app, folder, true)
                val c = create(0L)
                try {
                    // Essai : on écrit et on relit dans le même fichier (certains supports ne le permettent pas).
                    val t = byteArrayOf(1, 2, 3, 4)
                    val r = ByteArray(4)
                    if (c.write(t, 0, 4, 0L) != 4 || c.read(r, 0, 4, 0L) != 4 || !r.contentEquals(t)) throw IOException("This storage cannot be used")
                    val st = Os.fstatvfs(c.pfd.fileDescriptor)
                    val free = st.f_bavail * st.f_frsize
                    // On laisse de la place aux enregistrements (clé) ou au système (stockage interne).
                    maxBytes = minOf(free - (if (usb) 500L else 1500L) * MB, 24_000L * MB)
                    if (maxBytes < 700L * MB) throw TsHard("Not enough free space for timeshift")
                } catch (e: Exception) { c.close(); throw e }
                synchronized(lock) { chunks[0L] = c }
                return
            } catch (e: Exception) {
                if (why == null) why = e
                if (folder.isNotEmpty()) { Tshift.wipe(app, folder); folder = "" }
            }
        }
        throw TsHard(why?.message ?: "Cannot write in the storage")
    }

    private fun create(i: Long): TsChunk {
        val name = "ts%05d.ts".format(java.util.Locale.US, i)
        val f = Uri.parse(folder)
        if (f.scheme == "file") {
            val x = File(File(f.path ?: ""), name)
            val fd = ParcelFileDescriptor.open(x, ParcelFileDescriptor.MODE_READ_WRITE or ParcelFileDescriptor.MODE_CREATE or ParcelFileDescriptor.MODE_TRUNCATE)
            return TsChunk(fd) { x.delete() }
        }
        val doc = DocumentsContract.createDocument(app.contentResolver, f, "application/octet-stream", name)
            ?: throw IOException("Cannot write in the DVR folder")
        val fd = app.contentResolver.openFileDescriptor(doc, "rw") ?: throw IOException("Cannot write in the DVR folder")
        return TsChunk(fd) { DocumentsContract.deleteDocument(app.contentResolver, doc) }
    }

    // Efface le plus ancien fichier (on garde toujours les 3 derniers).
    private fun dropOldest(): Boolean {
        val c = synchronized(lock) {
            val i = first / CHUNK
            if (i >= head / CHUNK - 2) return false
            first = (i + 1) * CHUNK
            while (idx.size > 1 && idx[1][0] <= first) idx.removeAt(0)
            chunks.remove(i)
        } ?: return true
        c.close()
        try { c.del() } catch (e: Exception) { }
        return true
    }

    private fun put(b: ByteArray, off: Int, len: Int) {
        if (stopped) throw TsHard("Timeshift stopped")
        val now = System.currentTimeMillis()
        synchronized(lock) {
            if (fresh) { fresh = false; breaks.add(head); idx.add(longArrayOf(head, now)) }
            else if (now - idx.last()[1] >= 500L) idx.add(longArrayOf(head, now))
            Unit
        }
        var o = off
        var n = len
        while (n > 0) {
            val i = head / CHUNK
            val at = head % CHUNK
            val c = synchronized(lock) { chunks[i] } ?: run {
                while (head - synchronized(lock) { first } > maxBytes) if (!dropOldest()) break
                val x = try { create(i) } catch (e: Exception) { throw TsHard("Timeshift stopped: the storage does not answer") }
                synchronized(lock) { chunks[i] = x }
                x
            }
            val k = minOf(n.toLong(), CHUNK - at).toInt()
            val w = try { c.write(b, o, k, at) } catch (e: android.system.ErrnoException) {
                // Support plein : on efface le plus ancien et on continue.
                if (e.errno == android.system.OsConstants.ENOSPC && dropOldest()) continue
                throw TsHard(if (e.errno == android.system.OsConstants.ENOSPC) "Timeshift stopped: the storage is full" else "Timeshift stopped: the storage does not answer")
            }
            if (w <= 0) throw TsHard("Timeshift stopped: the storage does not answer")
            o += w
            n -= w
            head += w
        }
    }

    private val sink = object : OutputStream() {
        override fun write(b: Int) { put(byteArrayOf(b.toByte()), 0, 1) }
        override fun write(b: ByteArray, off: Int, len: Int) { put(b, off, len) }
    }

    // Coupure du flux : on se reconnecte et on continue à la suite (nouveau morceau).
    private suspend fun pump() {
        var fails = 0
        while (!stopped) {
            val before = head
            var last = "The channel stopped"
            fresh = true
            try {
                if (hls) Dvr.hlsTo(url, hdrs, sink) else raw()
            } catch (e: CancellationException) { throw e
            } catch (e: TsHard) { throw e
            } catch (e: IOException) { last = e.message ?: last }
            if (stopped) return
            if (head > before) fails = 0
            else if (++fails >= (if (head == 0L) 4 else 15)) throw IOException(last)
            delay(if (head > before) 500L else 2000L)
        }
    }

    private suspend fun raw() {
        // Xtream : le flux .ts direct plutôt que le HLS ; une vraie liste HLS est lue morceau par morceau.
        val xt = Regex("/live/[^/]+/[^/]+/\\d+\\.m3u8$").containsMatchIn(url)
        if (!xt && url.contains("m3u8", true)) { hls = true; Dvr.hlsTo(url, hdrs, sink); return }
        var list = false
        val c = open(if (xt) url.removeSuffix(".m3u8") + ".ts" else url)
        try {
            if (stopped) return
            c.inputStream.use { ins ->
                val buf = ByteArray(65536)
                var seen = false
                while (!stopped) {
                    val n = ins.read(buf)
                    if (n < 0) break
                    if (!seen && n > 8) {
                        seen = true
                        if (String(buf, 0, 7, Charsets.ISO_8859_1) == "#EXTM3U") { list = true; break }
                        // Seul le format habituel de la télévision (MPEG-TS) peut être repris au milieu.
                        if (n > 376 && (0 until 188).none { buf[it] == SYNC && buf[it + 188] == SYNC }) throw TsHard("Timeshift is not possible with this channel's format")
                    }
                    put(buf, 0, n)
                }
            }
        } finally {
            conn = null
            c.disconnect()
        }
        if (list) { hls = true; Dvr.hlsTo(url, hdrs, sink) }
    }

    private fun open(url: String): HttpURLConnection {
        var u = url
        for (i in 0 until 6) {
            val c = URL(u).openConnection() as HttpURLConnection
            conn = c
            c.connectTimeout = 15000
            c.readTimeout = 15000
            c.instanceFollowRedirects = false
            hdrs.forEach { (k, v) -> c.setRequestProperty(k, v) }
            val code = c.responseCode
            if (code in 300..399) {
                val loc = c.getHeaderField("Location") ?: throw IOException("Bad redirect")
                u = URL(URL(u), loc).toString()
                c.disconnect()
                continue
            }
            if (code != 200) {
                c.disconnect()
                throw IOException("Your provider refused the connection ($code)")
            }
            return c
        }
        throw IOException("Too many redirects")
    }

    // ---- Lecture ----

    override fun firstTime(): Long = synchronized(lock) { idx.firstOrNull()?.get(1) } ?: System.currentTimeMillis()

    // Point de départ pour l'heure t : [octet (début d'un paquet), heure].
    override fun find(t: Long): LongArray? = synchronized(lock) {
        if (idx.isEmpty()) return@synchronized null
        var lo = 0
        var hi = idx.size - 1
        while (lo < hi) { val m = (lo + hi + 1) / 2; if (idx[m][1] <= t) lo = m else hi = m - 1 }
        spot(idx[lo])
    }

    private fun spot(e: LongArray): LongArray {
        val o = maxOf(e[0], first)
        val base = breaks.lastOrNull { it <= o } ?: 0L
        // Paquets de 188 octets, comptés depuis le début de la connexion ; jamais avant le plus ancien octet gardé.
        var p = base + (o - base) / 188L * 188L
        if (p < first) p += 188L
        return longArrayOf(p, e[1])
    }

    override fun next(): LongArray? = synchronized(lock) {
        val e = readEnd
        if (stopped || idx.isEmpty()) return@synchronized null
        if (e < first) return@synchronized spot(idx[0])
        if (e in breaks) idx.firstOrNull { it[0] == e }?.let { spot(it) } else null
    }

    // Lecture à la position « pos » d'un morceau commencé à « from ». Attend les données au bord du direct ; -1 = fin du morceau.
    override fun read(from: Long, pos: Long, b: ByteArray, off: Int, len: Int): Int {
        while (true) {
            var c: TsChunk? = null
            var n = 0
            val fin = synchronized(lock) {
                val cut = breaks.firstOrNull { it > from } ?: Long.MAX_VALUE
                val lim = minOf(cut, head)
                if (stopped || pos < first) true
                else if (pos < lim) {
                    c = chunks[pos / CHUNK]
                    n = minOf(len.toLong(), lim - pos, CHUNK - pos % CHUNK).toInt()
                    c == null
                } else pos >= cut || failed
            }
            if (fin) { readEnd = pos; return -1 }
            val k = c
            if (k != null) {
                val r = try { k.read(b, off, n, pos % CHUNK) } catch (e: android.system.ErrnoException) { throw IOException("Timeshift: the storage does not answer", e) }
                if (r > 0) return r
                if (r < 0) { readEnd = pos; return -1 }
            }
            try { Thread.sleep(20) } catch (e: InterruptedException) { Thread.currentThread().interrupt(); throw InterruptedIOException() }
        }
    }

    private companion object {
        const val MB = 1_000_000L
        const val CHUNK = 64L * 1024 * 1024
        const val SYNC: Byte = 0x47
    }
}

// Donne au lecteur les fichiers du timeshift comme un flux continu, à partir d'un octet.
class TsReader(private val s: TsData, private val from: Long) : BaseDataSource(false) {
    private var pos = 0L
    private var spec: DataSpec? = null

    override fun open(dataSpec: DataSpec): Long {
        transferInitializing(dataSpec)
        pos = from + dataSpec.position
        spec = dataSpec
        s.enter()
        transferStarted(dataSpec)
        return C.LENGTH_UNSET.toLong()
    }

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
        if (length == 0) return 0
        val n = s.read(from, pos, buffer, offset, length)
        if (n < 0) return C.RESULT_END_OF_INPUT
        pos += n
        bytesTransferred(n)
        return n
    }

    override fun getUri(): Uri? = spec?.uri

    override fun close() { if (spec != null) { spec = null; s.exit(); transferEnded() } }
}
