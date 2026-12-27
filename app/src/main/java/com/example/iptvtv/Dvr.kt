package com.example.iptvtv

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.asContextElement
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.OutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap

// kind : "rec" (enregistrement) ou "rem" (rappel) ; state : scheduled / recording / done / failed
data class Rec(
    val id: String, val chId: Int, val chName: String, val url: String, val title: String,
    val start: Long, val stop: Long, val kind: String, val state: String,
    val path: String = "", val note: String = "",
    val thumb: String = "", val logo: String = "",
    val trimIn: Long = 0L, val trimOut: Long = 0L
)

fun loadRecs(c: Context): List<Rec> {
    val s = c.getSharedPreferences("rec", 0).getString("j", null) ?: return emptyList()
    return try {
        val a = JSONArray(s)
        (0 until a.length()).map {
            val x = a.getJSONObject(it)
            Rec(
                x.optString("i"), x.optInt("c"), x.optString("n"), x.optString("u"), x.optString("t"),
                x.optLong("s"), x.optLong("e"), x.optString("k"), x.optString("st"),
                x.optString("p"), x.optString("no"), x.optString("th"), x.optString("lg"),
                x.optLong("ti"), x.optLong("to")
            )
        }
    } catch (ex: Exception) {
        emptyList()
    }
}

fun saveRecs(c: Context, l: List<Rec>) {
    val a = JSONArray()
    for (r in l) {
        a.put(
            JSONObject().put("i", r.id).put("c", r.chId).put("n", r.chName).put("u", r.url).put("t", r.title)
                .put("s", r.start).put("e", r.stop).put("k", r.kind).put("st", r.state)
                .put("p", r.path).put("no", r.note).put("th", r.thumb).put("lg", r.logo).put("ti", r.trimIn).put("to", r.trimOut)
        )
    }
    c.getSharedPreferences("rec", 0).edit().putString("j", a.toString()).apply()
    RecAlarm.plan(c, l)     // le réveil suit la liste
}

internal class Counter(private val clock: () -> Long = { System.currentTimeMillis() }) {
    var at = 0L         // premières images reçues
    var why = ""        // dernière raison d'un échec
    var n: Long = 0L
        set(v) {
            val t = clock()
            if (field == 0L && v > 0L) at = t
            else if (v > field && t - last > HOLE) lost += t - last
            if (v > field) last = t
            field = v
        }
    var last = 0L       // dernières images reçues
    private var lost = 0L
    // Temps sans images depuis le début : les trous, et la fin si elle manque.
    fun gone(end: Long): Long = if (n == 0L) 0L else lost + (end - last).let { if (it > HOLE) it else 0L }
    private companion object { const val HOLE = 20_000L }
}

object Dvr {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val jobs = ConcurrentHashMap<String, Job>()
    var tick by mutableStateOf(0)
    private val caching = ConcurrentHashMap.newKeySet<String>()
    private val cacheFailed = ConcurrentHashMap.newKeySet<String>()

    private fun thumbFile(ctx: Context, id: String): File =
        File(File(ctx.filesDir, "thumbs"), id.replace(Regex("[^A-Za-z0-9_-]"), "_") + ".img")

    // Copie l'image du programme dans le stockage de l'app : elle reste disponible même si le guide ou le site l'oublie
    fun cacheThumb(ctx: Context, id: String) {
        val app = ctx.applicationContext
        if (cacheFailed.contains(id) || !caching.add(id)) return
        scope.launch {
            try {
                val r = loadRecs(app).firstOrNull { it.id == id }
                val url = r?.thumb.orEmpty()
                if (url.startsWith("http")) {
                    val f = thumbFile(app, id)
                    f.parentFile?.mkdirs()
                    val c = java.net.URL(url).openConnection() as java.net.HttpURLConnection
                    c.connectTimeout = 10000
                    c.readTimeout = 15000
                    c.instanceFollowRedirects = true
                    c.inputStream.use { i -> f.outputStream().use { o -> i.copyTo(o) } }
                    if (f.length() > 500L) update(app, id) { it.copy(thumb = Uri.fromFile(f).toString()) }
                    else { f.delete(); cacheFailed.add(id) }
                }
            } catch (e: Exception) {
                cacheFailed.add(id)
            } finally {
                caching.remove(id)
            }
        }
    }

    @Synchronized
    fun update(ctx: Context, id: String, f: (Rec) -> Rec) {
        saveRecs(ctx, loadRecs(ctx).map { if (it.id == id) f(it) else it })
        tick++
    }

    // Écrit tout de suite sur le disque : l'app peut être fermée juste après.
    private fun flush(ctx: Context) { try { ctx.getSharedPreferences("rec", 0).edit().commit() } catch (e: Exception) { } }

    // Au démarrage de l'app : un enregistrement en cours dans un ancien processus garde ce qui est déjà sur le disque,
    // et reprend si le programme n'est pas fini. Les fichiers perdus par les anciennes versions reviennent dans la liste.
    fun cleanup(ctx: Context, cfg: Cfg) {
        val now = System.currentTimeMillis()
        cleaned = true
        // D'un bloc : l'app et le service d'arrière-plan peuvent passer ici en même temps.
        synchronized(this) {
            saveRecs(ctx, loadRecs(ctx).filter { !(it.kind == "rem" && it.state != "scheduled" && it.stop < now - 86400000L) })
            for (r in loadRecs(ctx)) if (r.state == "recording" && !jobs.containsKey(r.id)) closePart(ctx, r.id, "Incomplete: the app was closed during the recording", cfg)
        }
        try { findLost(ctx, cfg) } catch (e: Exception) { }
        tick++
    }

    // Taille (-1 = illisible, ex. clé USB pas encore prête) et heure de la dernière écriture (0 = inconnue).
    private fun sizeOf(ctx: Context, path: String): Pair<Long, Long> {
        if (path.isBlank()) return Pair(0L, 0L)
        return try {
            val u = Uri.parse(path)
            if (u.scheme == "file") File(u.path ?: "").let { Pair(it.length(), it.lastModified()) }
            else ctx.contentResolver.query(
                u, arrayOf(DocumentsContract.Document.COLUMN_SIZE, DocumentsContract.Document.COLUMN_LAST_MODIFIED), null, null, null
            )?.use { q -> if (q.moveToFirst()) Pair(if (q.isNull(0)) -1L else q.getLong(0), if (q.isNull(1)) 0L else q.getLong(1)) else null } ?: Pair(-1L, 0L)
        } catch (e: Exception) { Pair(-1L, 0L) }
    }

    private fun deleteFile(ctx: Context, path: String) {
        if (path.isBlank()) return
        try {
            val u = Uri.parse(path)
            if (u.scheme == "file") File(u.path ?: "").delete()
            else DocumentsContract.deleteDocument(ctx.contentResolver, u)
        } catch (ex: Exception) { }
    }

    // Enregistrement coupé : la partie déjà écrite devient un enregistrement terminé. S'il reste du temps, la suite est
    // programmée tout de suite dans un nouveau fichier (elle garde l'identifiant du programme : « Stop recording » marche partout).
    @Synchronized
    private fun closePart(ctx: Context, id: String, why: String, cfg: Cfg) {
        val l = loadRecs(ctx)
        val r = l.firstOrNull { it.id == id } ?: return
        val now = System.currentTimeMillis()
        val (size, wrote) = sizeOf(ctx, r.path)
        val more = r.stop + cfg.recStop * 60000L - now > 60000L
        val end = (if (wrote > 0L) minOf(wrote, now) else minOf(now, r.stop)).coerceAtLeast(r.start + 60000L)
        val new: List<Rec> = when {
            size == 0L -> {
                deleteFile(ctx, r.path)
                listOf(if (more) r.copy(state = "scheduled", path = "", start = maxOf(r.start, now)) else r.copy(state = "failed", path = "", note = "Interrupted"))
            }
            !more -> listOf(r.copy(state = "done", note = why, stop = end))
            else -> {
                val n = l.count { it.id.startsWith(id + "_p") } + 1
                val base = r.title.replace(Regex(" \\(part \\d+\\)$"), "")
                val pid = id + "_p" + now
                var th = r.thumb
                // Sa propre copie de l'image : effacer une partie ne touche pas l'autre.
                try {
                    val f = thumbFile(ctx, id)
                    if (r.thumb.startsWith("file") && f.exists()) { val g = thumbFile(ctx, pid); f.copyTo(g, true); th = Uri.fromFile(g).toString() }
                } catch (e: Exception) { }
                listOf(
                    r.copy(id = pid, title = "$base (part $n)", state = "done", note = why, stop = end, thumb = th),
                    r.copy(title = "$base (part ${n + 1})", state = "scheduled", path = "", note = "", start = maxOf(r.start, now), trimIn = 0L, trimOut = 0L)
                )
            }
        }
        saveRecs(ctx, l.flatMap { if (it.id == id) new else listOf(it) })
        flush(ctx)
        tick++
    }

    // Fichiers d'enregistrement que l'app ne connaît plus (avant, un enregistrement interrompu perdait son fichier).
    private val LOST = Regex("^(.+?) - (.+) - (\\d{8}_\\d{4})(?: ?\\(\\d+\\))?\\.ts$")
    private class Found(val name: String, val path: String, val key: String, val size: Long, val wrote: Long)

    private fun findLost(ctx: Context, cfg: Cfg) {
        val files = ArrayList<Found>()
        File(ctx.getExternalFilesDir(null) ?: ctx.filesDir, "Recordings").listFiles()?.forEach { f ->
            if (f.isFile) files.add(Found(f.name, Uri.fromFile(f).toString(), f.path, f.length(), f.lastModified()))
        }
        if (cfg.dvrUri.isNotBlank()) try {
            val tree = Uri.parse(cfg.dvrUri)
            val kids = DocumentsContract.buildChildDocumentsUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree))
            ctx.contentResolver.query(
                kids, arrayOf(
                    DocumentsContract.Document.COLUMN_DOCUMENT_ID, DocumentsContract.Document.COLUMN_DISPLAY_NAME,
                    DocumentsContract.Document.COLUMN_SIZE, DocumentsContract.Document.COLUMN_LAST_MODIFIED
                ), null, null, null
            )?.use { q ->
                while (q.moveToNext()) {
                    val d = q.getString(0) ?: continue
                    files.add(Found(q.getString(1).orEmpty(), DocumentsContract.buildDocumentUriUsingTree(tree, d).toString(), d, q.getLong(2), q.getLong(3)))
                }
            }
        } catch (e: Exception) { }
        val now = System.currentTimeMillis()
        val df = SimpleDateFormat("yyyyMMdd_HHmm", Locale.US)
        synchronized(this) {
            var l = loadRecs(ctx)
            val known = l.mapNotNull { r ->
                if (r.path.isBlank()) null
                else try { val u = Uri.parse(r.path); if (u.scheme == "file") u.path else DocumentsContract.getDocumentId(u) } catch (e: Exception) { null }
            }.toHashSet()
            var changed = false
            for (f in files) {
                // Trop petit pour être regardé, ou écrit à l'instant (peut-être en cours) : ignoré.
                if (f.key in known || f.size < 500_000L || now - f.wrote < 120_000L) continue
                val m = LOST.find(f.name) ?: continue
                val at = try { df.parse(m.groupValues[3])?.time } catch (e: Exception) { null } ?: continue
                val end = if (f.wrote > at && f.wrote < at + 12 * 3600_000L) f.wrote else at + 3600_000L
                val old = l.firstOrNull { it.kind == "rec" && it.state == "failed" && it.path.isBlank() && fileName(it) == f.name }
                l = if (old != null) l.map { if (it.id == old.id) it.copy(state = "done", path = f.path, stop = end, note = "Incomplete: the app was closed during the recording") else it }
                else l + Rec(
                    "found_" + Integer.toHexString(f.key.hashCode()), Int.MIN_VALUE, m.groupValues[1], "", m.groupValues[2], at, end, "rec", "done",
                    path = f.path, note = "Incomplete: recovered from the disk"
                )
                changed = true
            }
            if (changed) saveRecs(ctx, l)
        }
    }

    // Enregistrements en cours (question posée avant de quitter).
    fun running(ctx: Context): List<Rec> = loadRecs(ctx).filter { it.state == "recording" && jobs.containsKey(it.id) }

    // Pour le service qui garde l'app en vie pendant un enregistrement.
    fun active(): Boolean = jobs.isNotEmpty()
    fun current(ctx: Context): List<Rec> = loadRecs(ctx).filter { jobs.containsKey(it.id) }

    // ----- Enregistrements programmés : la même règle pour l'app ouverte et pour le service d'arrière-plan -----
    @Volatile var cleaned = false
    private const val NO_DISK = "The drive was not found"
    // Ce qu'attend un enregistrement dont l'heure est passée.
    private val waits = ConcurrentHashMap<String, String>()

    // Le dossier choisi répond-il ? (clé débranchée, ou pas encore réveillée)
    private fun diskReady(ctx: Context, cfg: Cfg): Boolean {
        if (cfg.dvrUri.isBlank()) return true
        return try {
            val tree = Uri.parse(cfg.dvrUri)
            val dir = DocumentsContract.buildDocumentUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree))
            ctx.contentResolver.query(dir, arrayOf(DocumentsContract.Document.COLUMN_DOCUMENT_ID), null, null, null)?.use { it.moveToFirst() } ?: false
        } catch (e: Exception) { false }
    }

    // Un enregistrement programmé : lancé si c'est l'heure (vrai), manqué si le programme est fini. (hors du fil principal)
    fun due(ctx: Context, r: Rec, cfg: Cfg): Boolean {
        val now = System.currentTimeMillis()
        if (now >= r.stop + cfg.recStop * 60000L) {
            val why = waits.remove(r.id) ?: if (r.id in OneLine.waited) "Another recording was using your connection" else "The Shield was off or Elite TV could not start"
            if (loadRecs(ctx).none { it.id == r.id && it.state == "scheduled" }) return false
            update(ctx, r.id) { if (it.state == "scheduled") it.copy(state = "failed", note = why) else it }
            RecNews.add(ctx, r.id)
            return false
        }
        if (now < r.start - cfg.recStart * 60000L) return false
        val h = OneLine.holder(r.url)
        if (h != null) {
            // Une seule connexion : l'autre enregistrement finit d'abord ; dans sa marge de fin, il laisse la place.
            OneLine.waited.add(r.id)
            val o = loadRecs(ctx).firstOrNull { it.id == h.id }
            if (h.id != r.id && o != null && now >= o.stop) stop(h.id)
            return false
        }
        if (!diskReady(ctx, cfg)) {
            // Jamais ailleurs que dans le dossier choisi : on attend la clé jusqu'à la fin du programme.
            if (waits.put(r.id, NO_DISK) == null && RecService.seen) say(ctx.applicationContext, tr(NO_DISK) + ". " + tr("Waiting for it to record: " + own(r.title)))
            return false
        }
        start(ctx, r, cfg)
        return true
    }

    // Un enregistrement programmé commence dans la minute, ou attend encore (clé, connexion).
    fun pending(ctx: Context): Boolean {
        val l = loadRecs(ctx).filter { it.kind == "rec" && it.state == "scheduled" }
        if (l.isEmpty()) return false
        val cfg = loadCfg(ctx)
        val now = System.currentTimeMillis()
        return l.any { now >= it.start - cfg.recStart * 60000L - 90_000L && now < it.stop + cfg.recStop * 60000L }
    }

    // Un passage du service d'arrière-plan.
    fun turn(ctx: Context) {
        val cfg = loadCfg(ctx)
        if (!cleaned) cleanup(ctx, cfg)
        for (r in loadRecs(ctx)) if (r.kind == "rec" && r.state == "scheduled") due(ctx, r, cfg)
    }

    // La raison d'un échec, en clair.
    private fun why(e: Exception): String {
        val m = e.message.orEmpty()
        val code = if (m.startsWith("HTTP ")) m.substring(5).trim().toIntOrNull() ?: 0 else 0
        return when {
            code == 404 || code in 500..508 -> "The channel did not answer"
            code >= 400 -> "Your provider refused the connection (used on another device?)"
            e is java.net.UnknownHostException || m.contains("ENETUNREACH") || m.contains("Network is unreachable") -> "No internet connection"
            e is java.net.SocketTimeoutException || e is java.net.ConnectException -> "The channel did not answer"
            m == "No data received" -> "The channel sent no picture"
            e is java.io.FileNotFoundException || e is IllegalArgumentException || e is SecurityException || m.startsWith("Cannot ") -> NO_DISK
            else -> m.ifBlank { "Error" }
        }
    }

    // On quitte l'app : ce qui est enregistré est gardé, et la suite n'est pas reprise au prochain lancement.
    @Synchronized
    fun closeAll(ctx: Context) {
        val now = System.currentTimeMillis()
        val ids = running(ctx).map { it.id }.toHashSet()
        saveRecs(ctx, loadRecs(ctx).map { if (it.id in ids) it.copy(state = "done", stop = now.coerceAtMost(it.stop).coerceAtLeast(it.start + 60000L)) else it })
        flush(ctx)
        for (id in ids) jobs[id]?.cancel()
    }

    // Enregistrements programmés : heure du guide et adresse de la chaîne (identifiants ou serveur changés) remises à jour.
    @Synchronized
    fun refresh(ctx: Context, chans: List<Channel>, progs: Map<String, List<Prog>>, cfg: Cfg) {
        val l = loadRecs(ctx)
        if (l.none { it.kind == "rec" && it.state == "scheduled" }) return
        val by = chans.associateBy { it.id }
        val ch = Follow.changes(l, cfg.recStart * 60000L, System.currentTimeMillis()) { id -> by[id]?.let { progs[it.epgId] }.orEmpty() }
        val web = ArrayList<String>()
        val new = l.mapNotNull { r ->
            if (r.kind != "rec" || r.state != "scheduled" || jobs.containsKey(r.id)) return@mapNotNull r
            if (r.id in ch && ch[r.id] == null) { try { thumbFile(ctx, r.id).delete() } catch (e: Exception) { }; return@mapNotNull null }
            val u = by[r.chId]?.url.orEmpty().ifBlank { r.url }
            val p = ch[r.id] ?: return@mapNotNull if (u == r.url) r else r.copy(url = u)
            val id = "${r.chId}_${p.start}_rec"
            var th = r.thumb
            if (id != r.id) {
                try {
                    val f = thumbFile(ctx, r.id)
                    if (th.startsWith("file") && f.exists()) { val g = thumbFile(ctx, id); f.copyTo(g, true); f.delete(); th = Uri.fromFile(g).toString() }
                } catch (e: Exception) { }
                if (th.startsWith("http")) web.add(id)
            }
            r.copy(id = id, url = u, start = p.start, stop = p.stop, thumb = th)
        }
        if (new == l) return
        saveRecs(ctx, new)
        tick++
        for (id in web) cacheThumb(ctx, id)
    }

    @Synchronized
    fun schedule(ctx: Context, ch: Channel, p: Prog, kind: String, ask: Boolean = true) {
        val id = "${ch.id}_${p.start}_$kind"
        if (jobs.containsKey(id)) return     // déjà en cours d'enregistrement
        // Même programme déjà enregistré en partie (arrêté, puis repris) : l'ancien enregistrement reste dans la liste, sous un autre identifiant.
        if (kind == "rem") RemCard.asked(ctx, id, p.start, loadCfg(ctx).remLead)
        val l = loadRecs(ctx).mapNotNull { if (it.id != id) it else if (kind == "rec" && it.path.isNotBlank()) aside(ctx, it) else null }
        saveRecs(
            ctx,
            l + Rec(id, ch.id, ch.name, ch.url, p.title, p.start, p.stop, kind, "scheduled", thumb = p.icon, logo = ch.icon)
        )
        // Deux enregistrements en même temps avec une seule connexion : l'app demande lequel garder (les marges ne comptent pas).
        val k = if (kind == "rec" && ask) OneLine.key(ch.url) else ""
        if (k.isNotEmpty()) {
            val from = maxOf(p.start, System.currentTimeMillis())
            l.firstOrNull {
                it.kind == "rec" && (it.state == "scheduled" || it.state == "recording") && OneLine.key(it.url) == k &&
                    minOf(it.stop, p.stop) - maxOf(it.start, from) > 60000L
            }?.let { OneLine.clash = Pair(id, it.id) }
        }
        tick++
        if (p.icon.startsWith("http")) cacheThumb(ctx, id)
    }

    private fun aside(ctx: Context, r: Rec): Rec {
        val pid = r.id + "_p" + System.currentTimeMillis()
        var th = r.thumb
        try {
            val f = thumbFile(ctx, r.id)
            if (r.thumb.startsWith("file") && f.exists()) { val g = thumbFile(ctx, pid); f.copyTo(g, true); th = Uri.fromFile(g).toString() }
        } catch (e: Exception) { }
        // Où on en était dans sa lecture : suit l'ancien enregistrement, le nouveau commence à zéro.
        Watch.get(ctx, r.id)?.let { w -> Watch.set(ctx, pid, w.first, w.second); Watch.clear(ctx, r.id) }
        return r.copy(id = pid, thumb = th)
    }

    // Enregistrer un programme déjà commencé : tout de suite, sans attendre le prochain passage du minuteur.
    // Faux : un autre enregistrement tient la connexion (l'app demande lequel garder).
    fun startNow(ctx: Context, ch: Channel, p: Prog, cfg: Cfg): Boolean {
        schedule(ctx, ch, p, "rec")
        if (OneLine.holder(ch.url) != null) return false
        loadRecs(ctx).firstOrNull { it.id == "${ch.id}_${p.start}_rec" && it.state == "scheduled" }?.let { start(ctx, it, cfg) }
        return true
    }

    // « Cancel / Stop recording » d'un menu : en cours, on arrête et on garde ce qui est enregistré ; pas commencé, on annule.
    fun unrec(ctx: Context, id: String) { if (jobs.containsKey(id)) stop(id) else remove(ctx, id) }

    @Synchronized
    fun remove(ctx: Context, id: String) {
        // Un épisode annulé à la main n'est pas reprogrammé par la règle de série.
        if (id.endsWith("_rec")) {
            val sp = ctx.getSharedPreferences("series_skip", 0)
            sp.edit().putStringSet("s", (sp.getStringSet("s", emptySet()) ?: emptySet()) + id).apply()
        }
        jobs[id]?.cancel()
        try { thumbFile(ctx, id).delete() } catch (e: Exception) { }
        saveRecs(ctx, loadRecs(ctx).filter { it.id != id })
        tick++
    }

    fun stop(id: String) {
        jobs[id]?.cancel()
    }

    fun delete(ctx: Context, r: Rec) {
        jobs[r.id]?.cancel()
        if (r.path.isNotBlank()) {
            try {
                val u = Uri.parse(r.path)
                if (u.scheme == "file") File(u.path ?: "").delete()
                else DocumentsContract.deleteDocument(ctx.contentResolver, u)
            } catch (ex: Exception) { }
        }
        remove(ctx, r.id)
    }

    // Écriture sur le disque : ses erreurs (plein, clé retirée) ne sont pas des coupures du flux, inutile de se reconnecter.
    private class DiskError(val e: IOException) : IOException(e.message, e) {
        private val t = (e.message.orEmpty() + " " + e.cause?.message.orEmpty())
        val full = t.contains("ENOSPC") || t.contains("No space", true)
        val tooBig = t.contains("EFBIG") || t.contains("File too large", true)
    }
    // s : enregistrement regardé pendant qu'il s'écrit (abonnement à une seule connexion).
    private class DiskOut(private val o: OutputStream, val s: RecSess?) : OutputStream() {
        override fun write(b: Int) { try { o.write(b) } catch (e: IOException) { throw DiskError(e) } }
        override fun write(b: ByteArray, off: Int, len: Int) {
            try { o.write(b, off, len) } catch (e: IOException) { throw DiskError(e) }
            s?.wrote(b, off, len)
        }
        override fun flush() = o.flush()
        override fun close() = o.close()
    }

    private fun say(app: Context, text: String) {
        android.os.Handler(android.os.Looper.getMainLooper()).post {
            try { android.widget.Toast.makeText(app, text, android.widget.Toast.LENGTH_LONG).show() } catch (e: Exception) { }
        }
    }

    @Synchronized
    fun start(ctx: Context, r: Rec, cfg: Cfg) {
        if (jobs.containsKey(r.id)) return
        // Déjà fait entre-temps (l'app et le service regardent tous les deux la liste).
        if (loadRecs(ctx).none { it.id == r.id && it.state == "scheduled" }) return
        // Une seule connexion, déjà prise par un autre enregistrement : on attend son tour.
        val key = OneLine.key(r.url)
        if (key.isNotEmpty() && OneLine.live.containsKey(key)) return
        val sess = if (key.isEmpty()) null else RecSess(r.id, r.chId, r.url, key).also { OneLine.live[key] = it }
        val app = ctx.applicationContext
        val job = scope.launch(start = kotlinx.coroutines.CoroutineStart.LAZY) {
            // Commencé en cours de programme : la durée affichée est celle de l'enregistrement.
            val t0 = System.currentTimeMillis()
            update(app, r.id) { it.copy(state = "recording", note = "", start = if (t0 > it.start + 60000L) minOf(t0, maxOf(it.start, it.stop - 60000L)) else it.start) }
            var path = ""
            var again = false
            val cnt = Counter()
            // Commencé en retard (clé absente, connexion refusée) : la raison est gardée, et le début est celui des images.
            val held = waits.remove(r.id)?.takeIf { t0 > r.start + 60000L }
            fun begun(x: Rec): Rec = if (cnt.at > t0 + 60000L) x.copy(start = minOf(cnt.at, maxOf(x.start, x.stop - 60000L))) else x
            fun late(): String = (held ?: if (cnt.at > t0 + 60000L) cnt.why.ifBlank { null } else null)?.let { "Incomplete: started late. $it" }.orEmpty()
            // Arrêt avant l'heure : ce qui est écrit reste un enregistrement qu'on peut lire, marqué incomplet.
            // Coupures pendant l'enregistrement : au moins 1 min perdue est signalée.
            fun holes(end: Long): String = cnt.gone(end).let { if (it >= 60_000L) "Incomplete: the connection was lost for ${(it + 30_000L) / 60_000L} min" else "" }
            // Fin manquante : la durée affichée s'arrête aux dernières images.
            fun ended(x: Rec, end: Long): Rec = if (cnt.n > 0L && end - cnt.last >= 60_000L) x.copy(stop = minOf(x.stop, cnt.last).coerceAtLeast(x.start + 60000L)) else x
            fun cut(why: String) {
                val now = System.currentTimeMillis()
                if (cnt.n > 0L) update(app, r.id) { begun(it).copy(state = "done", path = path, note = "Incomplete: $why", stop = now.coerceAtMost(it.stop).coerceAtLeast(it.start + 60000L)) }
                else { deleteFile(app, path); update(app, r.id) { it.copy(state = "failed", path = "", note = why) } }
                RecNews.add(app, r.id)
            }
            try {
                if (sess != null) OneLine.claim(sess)
                val endAt = r.stop + cfg.recStop * 60000L
                val (os, p) = openOut(app, cfg, r, sess)
                path = p
                // L'emplacement du fichier est noté dès le début : si l'app s'arrête, ce qui est écrit n'est pas perdu.
                update(app, r.id) { it.copy(path = p) }
                flush(app)
                val su = StreamHdr.split(r.url)
                os.use { out -> kotlinx.coroutines.withContext(recHdr.asContextElement(su.second)) { recordStream(su.first, DiskOut(out, sess), endAt, cnt) } }
                val fin = minOf(System.currentTimeMillis(), endAt)
                val lt = late().ifEmpty { holes(fin) }
                update(app, r.id) { ended(begun(it), fin).copy(state = "done", path = path, note = lt) }
                if (lt.isNotEmpty()) RecNews.add(app, r.id)
            } catch (ce: CancellationException) {
                val t = System.currentTimeMillis()
                // Arrêté à la main pendant qu'il attendait encore les premières images : pas de fichier vide.
                if (cnt.n == 0L && cnt.why.isNotEmpty()) { deleteFile(app, path); update(app, r.id) { it.copy(state = "failed", path = "", note = cnt.why) } }
                else update(app, r.id) { ended(begun(it).copy(state = "done", path = path, note = holes(t), stop = t.coerceAtMost(it.stop).coerceAtLeast(it.start + 60000L)), t) }
                throw ce
            } catch (ex: DiskError) {
                // Disque qui limite la taille d'un fichier (4 Go en FAT32) : la suite va dans un nouveau fichier.
                if (ex.tooBig && cnt.n > 0L) { closePart(app, r.id, "Long recording, saved in several files", cfg); again = true }
                else {
                    val why = if (ex.full) "The disk is full" else "The disk stopped responding"
                    cut(why)
                    say(app, tr(why) + ". " + tr("Recording stopped: " + own(r.title)))
                }
            } catch (ex: Exception) {
                cut(why(ex))
            } finally {
                if (sess != null) OneLine.release(sess)
                jobs.remove(r.id)
                // La suite dans un nouveau fichier part tout de suite : l'écran de l'app n'est peut-être plus là pour la lancer.
                if (again) loadRecs(app).firstOrNull { it.id == r.id && it.state == "scheduled" }?.let { start(app, it, cfg) }
                RecService.sync()
            }
        }
        jobs[r.id] = job
        job.start()
        RecService.on(app)
    }

    private fun safe(s: String): String = s.replace(Regex("[\\\\/:*?\"<>|]"), "_").take(40).trim()

    private fun fileName(r: Rec): String =
        safe(r.chName) + " - " + safe(r.title) + " - " + SimpleDateFormat("yyyyMMdd_HHmm", Locale.US).format(Date(r.start)) + ".ts"

    // Fichier ouvert en écriture ET en lecture, pour regarder la chaîne pendant l'enregistrement. null = pas possible ici : écriture simple.
    private fun shared(s: RecSess?, open: () -> android.os.ParcelFileDescriptor?): OutputStream? {
        if (s == null) return null
        return try {
            val p = open() ?: throw IOException("No access")
            val r = try { android.os.ParcelFileDescriptor.dup(p.fileDescriptor) } catch (e: Exception) { null }
            s.attach(r)
            android.os.ParcelFileDescriptor.AutoCloseOutputStream(p)
        } catch (e: Exception) { s.attach(null); null }
    }

    private fun openOut(ctx: Context, cfg: Cfg, r: Rec, sess: RecSess? = null): Pair<OutputStream, String> {
        val name = fileName(r)
        if (cfg.dvrUri.isNotBlank()) {
            val tree = Uri.parse(cfg.dvrUri)
            val parent = DocumentsContract.buildDocumentUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree))
            val doc = DocumentsContract.createDocument(ctx.contentResolver, parent, "application/octet-stream", name)
                ?: throw IOException("Cannot create a file in the DVR folder")
            val os = shared(sess) { ctx.contentResolver.openFileDescriptor(doc, "rw") }
                ?: ctx.contentResolver.openOutputStream(doc) ?: throw IOException("Cannot write in the DVR folder")
            return Pair(os, doc.toString())
        }
        val dir = File(ctx.getExternalFilesDir(null) ?: ctx.filesDir, "Recordings")
        dir.mkdirs()
        // Jamais par-dessus un fichier existant.
        var f = File(dir, name)
        var k = 1
        while (f.exists()) f = File(dir, name.removeSuffix(".ts") + " (${k++}).ts")
        val os = shared(sess) {
            android.os.ParcelFileDescriptor.open(f, android.os.ParcelFileDescriptor.MODE_READ_WRITE or android.os.ParcelFileDescriptor.MODE_CREATE or android.os.ParcelFileDescriptor.MODE_TRUNCATE)
        }
        return Pair(os ?: FileOutputStream(f), Uri.fromFile(f).toString())
    }

    private val recHdr = ThreadLocal<Map<String, String>>()

    private fun open(url: String): HttpURLConnection {
        var u = url
        for (i in 0 until 6) {
            val c = URL(u).openConnection() as HttpURLConnection
            c.connectTimeout = 15000
            c.readTimeout = 20000
            c.instanceFollowRedirects = false
            c.setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android TV) IPTV-TV")
            recHdr.get()?.forEach { (k, v) -> c.setRequestProperty(k, v) }
            val code = c.responseCode
            if (code in 300..399) {
                val loc = c.getHeaderField("Location") ?: throw IOException("Bad redirect")
                u = URL(URL(u), loc).toString()
                c.disconnect()
                continue
            }
            if (code != 200) {
                c.disconnect()
                throw IOException("HTTP $code")
            }
            return c
        }
        throw IOException("Too many redirects")
    }

    private fun httpText(url: String): String {
        val c = open(url)
        return try {
            c.inputStream.bufferedReader().use { it.readText() }
        } finally {
            c.disconnect()
        }
    }

    private fun downloadTo(url: String, out: OutputStream, cnt: Counter) {
        val c = open(url)
        try {
            c.inputStream.use { ins ->
                val buf = ByteArray(65536)
                while (true) {
                    val n = ins.read(buf)
                    if (n < 0) break
                    out.write(buf, 0, n)
                    cnt.n += n
                }
            }
        } finally {
            c.disconnect()
        }
    }

    // Coupure pendant l'enregistrement : on se reconnecte tout de suite et on continue dans le même fichier jusqu'à
    // l'heure de fin (comme TiviMate) ; un petit trou vaut mieux qu'un enregistrement coupé en deux.
    private suspend fun recordStream(url: String, out: OutputStream, endAt: Long, cnt: Counter) {
        var fails = 0
        var last: IOException? = null
        var alone = false
        while (System.currentTimeMillis() < endAt - 3000L) {
            currentCoroutineContext().ensureActive()
            val before = cnt.n
            (out as? DiskOut)?.s?.cut()
            try {
                recordOnce(url, out, endAt, cnt)
            } catch (ce: CancellationException) { throw ce
            } catch (ex: DiskError) { throw ex
            } catch (ex: IOException) {
                // Rien reçu du tout et plusieurs échecs de suite : le flux ne répond pas, on abandonne.
                // Une seule connexion : le fournisseur met parfois plus de temps à voir l'ancienne fermée.
                // Personne devant l'écran (réveil en veille, app fermée) : on insiste jusqu'à la fin du programme,
                // le réseau se réveille ou l'autre appareil libère la connexion.
                if (cnt.n == 0L) { cnt.why = why(ex); alone = alone || !RecService.seen; if (++fails >= (if ((out as? DiskOut)?.s != null) 8 else 3) && !alone) throw ex; last = ex }
            }
            if (cnt.n > before) fails = 0
            if (System.currentTimeMillis() < endAt - 3000L) kotlinx.coroutines.delay(if (fails > 10) 15000 else 2000)
        }
        if (cnt.n == 0L) throw last ?: IOException("No data received")
    }

    private suspend fun recordOnce(url: String, out: OutputStream, endAt: Long, cnt: Counter) {
        val m3u8 = Regex("/live/[^/]+/[^/]+/\\d+\\.m3u8$").containsMatchIn(url)
        if (m3u8) {
            // Xtream : le flux .ts direct est plus simple et plus fiable que le HLS.
            try {
                recordRaw(url.removeSuffix(".m3u8") + ".ts", out, endAt, cnt)
                return
            } catch (ex: IOException) {
                if (cnt.n > 0 || ex is DiskError) throw ex
            }
        }
        if (url.contains("m3u8", true)) recordHls(url, out, endAt, cnt) else recordRaw(url, out, endAt, cnt)
    }

    private suspend fun recordRaw(url: String, out: OutputStream, endAt: Long, cnt: Counter) {
        val c = open(url)
        try {
            c.inputStream.use { ins ->
                val buf = ByteArray(65536)
                while (System.currentTimeMillis() < endAt) {
                    currentCoroutineContext().ensureActive()
                    val n = ins.read(buf)
                    if (n < 0) break
                    out.write(buf, 0, n)
                    cnt.n += n
                }
            }
        } finally {
            c.disconnect()
        }
    }

    // Timeshift (Tshift.kt) d'une chaîne HLS : même lecture que l'enregistrement, sans heure de fin.
    suspend fun hlsTo(url: String, h: Map<String, String>, out: OutputStream) {
        kotlinx.coroutines.withContext(recHdr.asContextElement(h)) { recordHls(url, out, Long.MAX_VALUE, Counter()) }
    }

    private suspend fun recordHls(url: String, out: OutputStream, endAt: Long, cnt: Counter) {
        var mediaUrl = url
        var txt = httpText(mediaUrl)
        if (txt.contains("#EXT-X-STREAM-INF")) {
            var best = -1L
            var bestUri = ""
            val lines = txt.lines()
            for (i in lines.indices) {
                if (lines[i].startsWith("#EXT-X-STREAM-INF")) {
                    val bw = Regex("BANDWIDTH=(\\d+)").find(lines[i])?.groupValues?.get(1)?.toLongOrNull() ?: 0L
                    var j = i + 1
                    while (j < lines.size && (lines[j].isBlank() || lines[j].startsWith("#"))) j++
                    if (j < lines.size && bw >= best) {
                        best = bw
                        bestUri = lines[j].trim()
                    }
                }
            }
            if (bestUri.isEmpty()) throw IOException("Empty HLS playlist")
            mediaUrl = URL(URL(url), bestUri).toString()
        }
        val seen = HashSet<String>()
        val order = ArrayDeque<String>()
        var first = true
        var empties = 0
        while (System.currentTimeMillis() < endAt) {
            currentCoroutineContext().ensureActive()
            txt = httpText(mediaUrl)
            if (txt.contains("#EXT-X-KEY") && !txt.contains("METHOD=NONE")) throw IOException("Encrypted stream (not supported)")
            var target = 6.0
            Regex("#EXT-X-TARGETDURATION:(\\d+)").find(txt)?.let { target = it.groupValues[1].toDouble() }
            val segs = txt.lines().map { it.trim() }.filter { it.isNotEmpty() && !it.startsWith("#") }
                .map { URL(URL(mediaUrl), it).toString() }
            if (first) {
                first = false
                for (s in segs.dropLast(3)) seen.add(s)
            }
            var got = 0
            for (su in segs) {
                if (seen.add(su)) {
                    order.addLast(su)
                    if (order.size > 400) seen.remove(order.removeFirst())
                    downloadTo(su, out, cnt)
                    got++
                    if (System.currentTimeMillis() >= endAt) break
                }
            }
            if (txt.contains("#EXT-X-ENDLIST")) break
            if (got == 0) {
                empties++
                if (empties > 20) throw IOException("No new segments")
            } else {
                empties = 0
            }
            delay((target * 400).toLong().coerceAtLeast(1000L))
        }
    }
}
